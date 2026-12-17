<#
  Deploys PayLink on this laptop. Every minute it asks GitHub for the newest commit on main.
  When the commit is new and its CI passed, it starts that version with docker compose and checks
  /actuator/health. If the new version is not healthy, the version before it comes back.
  Setup and steps: docs/deployment.md

  powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1
  powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1 -TestCommit <sha>   (local test)
#>
param(
  # everything of the deployment lives here, outside the work folder
  [string]$DeployDir = "$env:USERPROFILE\Desktop\paylink-deploy",
  # only for testing: deploy this commit of the clone once, without asking GitHub or CI
  [string]$TestCommit
)

$Repo = 'devlO0o/paylink'
$Clone = Join-Path $DeployDir 'repo'
$Secrets = Join-Path $DeployDir 'secrets.env'
$Versions = Join-Path $DeployDir 'versions.txt'  # versions that were healthy, the last one runs
$Failed = Join-Path $DeployDir 'failed.txt'      # versions that failed, never tried again
$LogFile = Join-Path $DeployDir 'deploy.log'
$Project = 'paylink-deploy'                      # own compose project, so its own database volume
$Required = 'PAYLINK_ADMIN_PASSWORD', 'ELECTROCO_SIGNING_SECRET', 'TOPUPNET_CALLBACK_SECRET'
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Write-Log([string]$Message) {
  $line = '{0:yyyy-MM-dd HH:mm:ss}  {1}' -f (Get-Date), $Message
  Write-Host $line
  Add-Content -Path $LogFile -Value $line
}

# runs git or docker and stops when it fails
function Invoke-Tool {
  & $args[0] $args[1..($args.Count - 1)]
  if ($LASTEXITCODE -ne 0) { throw "$($args -join ' ') failed (exit code $LASTEXITCODE)" }
}

function Invoke-Compose {
  Invoke-Tool docker compose -p $Project --env-file $Secrets -f "$Clone\docker-compose.yml" @args
}

function Read-Lines([string]$Path) {
  if (Test-Path $Path) { @(Get-Content $Path | Where-Object { $_ }) } else { @() }
}

function Get-Running { Read-Lines $Versions | Select-Object -Last 1 }

function Get-Short([string]$Commit) { $Commit.Substring(0, 7) }

# the secrets stay in secrets.env on this laptop; the template is made once
function Test-Secrets {
  if (-not (Test-Path $Secrets)) {
    Set-Content $Secrets (@('# PayLink deployment secrets. Stays on this laptop, never in the repo.') +
      ($Required | ForEach-Object { "$_=" }))
    throw "fill in $Secrets first"
  }
  $values = @{}
  Get-Content $Secrets | Where-Object { $_ -match '^\s*([A-Z_]+)\s*=\s*(.*)$' } |
    ForEach-Object { $values[$Matches[1]] = $Matches[2].Trim() }
  $missing = $Required | Where-Object { -not $values[$_] }
  if ($missing) { throw "no value in $Secrets for: $($missing -join ', ')" }
  $port = if ($values['APP_PORT']) { $values['APP_PORT'] } else { '8080' }
  "http://localhost:$port/actuator/health"
}

# git ls-remote does not count against GitHub's limit of 60 API calls an hour
function Get-MainCommit {
  $line = & git ls-remote "https://github.com/$Repo.git" refs/heads/main
  if ($LASTEXITCODE -ne 0 -or -not $line) { throw 'cannot reach GitHub' }
  ($line -split '\s+')[0]
}

# the result of the CI job 'build' for a commit: success, failure or pending
function Get-CiResult([string]$Commit) {
  $answer = Invoke-RestMethod -Headers @{ 'User-Agent' = 'paylink-deploy' } `
    -Uri "https://api.github.com/repos/$Repo/commits/$Commit/check-runs"
  # a job that was run again has several results, the newest one counts
  $run = $answer.check_runs | Where-Object { $_.name -eq 'build' } |
    Sort-Object { [long]$_.id } | Select-Object -Last 1
  if (-not $run -or $run.status -ne 'completed') { return 'pending' }
  if ($run.conclusion -eq 'success') { 'success' } else { 'failure' }
}

function Test-Health([string]$Url) {
  try { (Invoke-RestMethod -Uri $Url -TimeoutSec 10).status -eq 'UP' } catch { $false }
}

# images that compose builds itself (app and mock billers), not postgres or rabbitmq
function Get-BuiltImages {
  & docker compose -p $Project --env-file $Secrets -f "$Clone\docker-compose.yml" config --images |
    Where-Object { $_ -like "$Project-*" } | ForEach-Object { ($_ -split ':')[0] }
}

# keeps the images of the version that runs and the one before it, for a rollback
function Remove-OldImages {
  $keep = @(Read-Lines $Versions | Select-Object -Last 2 | ForEach-Object { Get-Short $_ })
  # compose keeps a container whose image content did not change, so an old tag can still be in use
  $inUse = @(& docker ps -aq | ForEach-Object { & docker inspect -f '{{.Image}}' $_ })
  & docker images --format '{{.Repository}}:{{.Tag}}' --filter "reference=$Project-*" |
    Where-Object { ($_ -split ':')[1] -notin ($keep + 'latest') } |
    Where-Object { (& docker image inspect -f '{{.Id}}' $_) -notin $inUse } |
    ForEach-Object {
      & docker rmi $_ | Out-Null
      if ($LASTEXITCODE -eq 0) { Write-Log "removed image $_" }
    }
}

# starts a version that was built before; builds it again only if its images are gone
function Start-Version([string]$Commit) {
  Invoke-Tool git -C $Clone checkout --quiet --force --detach $Commit
  $build = '--no-build'
  foreach ($image in Get-BuiltImages) {
    & docker image inspect "${image}:$(Get-Short $Commit)" *> $null
    if ($LASTEXITCODE -eq 0) { Invoke-Tool docker tag "${image}:$(Get-Short $Commit)" $image }
    else { $build = '--build' }
  }
  Invoke-Compose up -d --wait --wait-timeout 300 --remove-orphans $build
}

function Deploy-Version([string]$Commit, [string]$HealthUrl) {
  $short = Get-Short $Commit
  Write-Log "deploying $short"
  $step = 'build'
  try {
    Invoke-Tool git -C $Clone fetch --quiet origin
    Invoke-Tool git -C $Clone checkout --quiet --force --detach $Commit
    Invoke-Compose build
    foreach ($image in Get-BuiltImages) { Invoke-Tool docker tag $image "${image}:$short" }
    $step = 'start'
    Invoke-Compose up -d --wait --wait-timeout 300 --remove-orphans
    $step = 'done'
  } catch {
    Write-Log "problem: $_"
  }
  # only a version that really started may count, the old one may still answer the health check
  if ($step -eq 'done' -and (Test-Health $HealthUrl)) {
    Add-Content $Versions $Commit
    Write-Log "$short is running and healthy"
    Remove-OldImages
    return
  }

  if ($step -eq 'build') {
    # CI built it already, so this is mostly a download problem on the laptop
    Write-Log "$short could not be built, the old version keeps running, trying again next minute"
  } else {
    Add-Content $Failed $Commit
    Write-Log "$short is NOT healthy"
  }
  $previous = Get-Running
  if (-not $previous) {
    Write-Log 'no older version to go back to'
    return
  }
  Write-Log "going back to $(Get-Short $previous)"
  try { Start-Version $previous } catch { Write-Log "problem: $_" }
  if (Test-Health $HealthUrl) { Write-Log "$(Get-Short $previous) is running again" }
  else { Write-Log "$(Get-Short $previous) is not healthy either, please look at it" }
  Remove-OldImages
}

function Invoke-Check {
  $healthUrl = Test-Secrets
  & docker info *> $null
  if ($LASTEXITCODE -ne 0) { throw 'Docker is not running' }
  if (-not (Test-Path "$Clone\.git")) {
    Write-Log "cloning $Repo into $Clone"
    Invoke-Tool git clone --quiet "https://github.com/$Repo.git" $Clone
  }
  if ($TestCommit) {
    Write-Log "TEST: deploying the local commit $TestCommit without asking GitHub"
    Deploy-Version (& git -C $Clone rev-parse $TestCommit) $healthUrl
    return
  }

  $main = Get-MainCommit
  if ($main -eq (Get-Running) -or $main -in (Read-Lines $Failed)) { return }
  $ci = Get-CiResult $main
  if ($ci -eq 'pending') {
    if ($script:waitingFor -ne $main) { Write-Log "$(Get-Short $main) is new, waiting for its CI" }
    $script:waitingFor = $main
  } elseif ($ci -eq 'failure') {
    Add-Content $Failed $main
    Write-Log "$(Get-Short $main) failed its CI, it is not deployed"
  } else {
    Deploy-Version $main $healthUrl
  }
}

New-Item -ItemType Directory -Force $DeployDir | Out-Null
Write-Log "started, checking main every minute (Ctrl+C stops it)"
while ($true) {
  try { Invoke-Check } catch { Write-Log "problem: $_" }
  if ($TestCommit) { break }
  Start-Sleep -Seconds 60
}
