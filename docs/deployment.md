# Deployment on a team laptop

PayLink is deployed on one team laptop with Docker Compose. The script `deploy/deploy.ps1` watches `main` on GitHub. When a new version has passed CI, it starts that version and checks that it is healthy. If it is not, the version before it comes back.

There is no GitHub runner on the laptop. The repository is public, so the script only reads from GitHub.

## What it does every minute

| # | Step | How |
|---|---|---|
| 1 | Find the newest commit on `main` | `git ls-remote` (doesn't count against GitHub's limit of 60 API calls an hour) |
| 2 | Skip it if it already runs, or if it failed before | `versions.txt` and `failed.txt` |
| 3 | Ask GitHub for the result of the CI job `build` | Only for a new commit. Still running: ask again next minute. Failed: never deployed |
| 4 | Build the images and give them the commit as a tag | `docker compose build`, then for example `paylink-deploy-app:0c9b6a2` |
| 5 | Start the new version | `docker compose up -d --wait`, which waits up to 5 minutes for the health checks |
| 6 | Check the health | `GET http://localhost:8080/actuator/health` must answer `UP` |
| 7a | Healthy | The commit is added to `versions.txt`. Old images are removed |
| 7b | Not healthy | The commit is added to `failed.txt`, and the version before it is started again from its kept images |

If the build itself fails, nothing changes: the old version keeps running, and the script tries again the next minute. CI has already built the same images, so a build failure on the laptop is usually a download problem.

## One-time setup

1. Install Git and Docker Desktop, and start Docker Desktop.
2. Stop PayLink in your work folder if it runs. Both use the same ports (8080, 9101 to 9103).
3. Run the script once. It creates the folder `Desktop\paylink-deploy` and an empty `secrets.env` there, then waits:

   ```powershell
   powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1
   ```

4. Press `Ctrl+C`, and fill in `Desktop\paylink-deploy\secrets.env`:

   ```
   PAYLINK_ADMIN_PASSWORD=at-least-8-characters
   ELECTROCO_SIGNING_SECRET=any-long-random-text
   TOPUPNET_CALLBACK_SECRET=any-long-random-text
   ```

   This file stays on the laptop. It is outside the repository, so it can't be committed. The first admin's login is `admin` with this password.

## Start and stop

Start it from the work folder, and leave the window open:

```powershell
powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1
```

`Ctrl+C` stops the checking. PayLink itself keeps running. To stop PayLink too, without deleting any data:

```powershell
docker compose -p paylink-deploy stop
```

## Files in `Desktop\paylink-deploy`

| File | What it is |
|---|---|
| `repo\` | A separate clone of the repository. The script checks out the version it deploys here, so never work in it |
| `secrets.env` | The 3 secrets. Only on this laptop |
| `versions.txt` | Every version that was healthy, one per line. The last line is the one that runs |
| `failed.txt` | Versions that failed CI or the health check. They are never tried again |
| `deploy.log` | What the script did and when |

To try a failed version again, delete its line from `failed.txt`.

To watch the log while the script runs, use PowerShell. Git Bash's `tail -f` locks the file on Windows, and then the script can't write to it:

```powershell
Get-Content $env:USERPROFILE\Desktop\paylink-deploy\deploy.log -Wait -Tail 20
```

## The database and the images

- **The database is never deleted.** The script never runs `docker compose down -v` and never removes a volume. The deployment has its own compose project, `paylink-deploy`, so its database is separate from the one in your work folder.
- **Only 2 versions of the images are kept:** the one that runs and the one before it, so a rollback needs no new build. The images of a version that failed are deleted. The Postgres and RabbitMQ images are never touched. An image that a container still uses is kept until that container is replaced: when a new version changes nothing in a service, Docker Compose keeps its container running on the older image.

## Rollback by hand

The script does this by itself after a failed health check. To go back to an older version yourself, for example `1a2b3c4`, whose images are still there:

```powershell
cd $env:USERPROFILE\Desktop\paylink-deploy
Get-Content versions.txt -Tail 1 | Add-Content failed.txt
cd repo
git checkout --detach 1a2b3c4
foreach ($i in 'app', 'electroco', 'aquaco', 'topupnet') { docker tag "paylink-deploy-${i}:1a2b3c4" "paylink-deploy-$i" }
docker compose -p paylink-deploy --env-file ..\secrets.env up -d --wait --no-build
git rev-parse HEAD | Add-Content ..\versions.txt
```

The second line writes the bad version, the one that runs now, into `failed.txt`. Don't skip it: the bad version passed the health check, so it isn't in `failed.txt` yet, and without that line the script would deploy it again a minute later. The last line tells the script which version runs now.

## Test it

**A good version:** with an empty `versions.txt`, start the script. It deploys the newest `main`, and the log ends with `... is running and healthy`.

**A broken version**, only on the laptop and never pushed: this version builds and passes CI, but the app listens on the wrong port, so the health check fails.

```powershell
cd $env:USERPROFILE\Desktop\paylink-deploy\repo
git checkout --detach (Get-Content ..\versions.txt -Tail 1)
Add-Content Dockerfile "`nENV SERVER_PORT=9999"
git commit -am "test: the app listens on the wrong port"
cd <your work folder>
powershell -ExecutionPolicy Bypass -File deploy\deploy.ps1 -TestCommit HEAD
```

`-TestCommit` deploys that one commit of the clone without asking GitHub, and then stops. The log must show `NOT healthy`, then `going back to ...` and `... is running again`. The test commit stays only in the clone.

## Limits

- **The laptop must be on and the window open.** When the laptop sleeps, nothing is deployed, and PayLink isn't reachable.
- **A rollback does not undo database changes.** If the new version added a migration, the old version runs on the new tables. Flyway lets it start, but the old code could fail if a column it needs was changed.
- **The health check only shows that the app started.** A bug in a payment is found by the tests in CI, not here.
- **Only one copy of PayLink may run**, because the retry and SMS jobs are written for one copy.
