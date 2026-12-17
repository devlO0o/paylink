# Deployment comparison

- **Date:** 17 December 2026
- **Author:** Thomas Sameh

PayLink runs today with Docker Compose on a laptop in our team. This page compares that with two ways to run it in the cloud. We use AWS in Frankfurt as the example, because it is easy to check the prices.

## The three options

| | A. Our laptop | B. Virtual machine | C. Managed container service |
|---|---|---|---|
| What it is | Docker Compose on our own computer | A rented server (EC2) with the same Docker Compose | AWS runs our container (ECS Fargate), the database (RDS) and RabbitMQ (Amazon MQ) |
| What we change | Nothing | Almost nothing, it is the same compose file | The image goes to a registry, and the addresses of the database and RabbitMQ come from the environment |
| **Cost per month** | 0, we already have it | about **$42** | about **$251** |
| **Scaling** | None. It shares the CPU and memory with our other work | Change to a bigger server, with a short stop | More CPU and memory, or more copies of the app behind the load balancer |
| **Who fixes problems** | We do, and only while the laptop is on | We do: updates, security, backups, restarts | AWS keeps the machines, the database and the backups alive. We keep only the app |
| **Biggest risk** | The laptop is closed or the internet stops, and PayLink is down. One broken disk loses all the data | One server. If it fails, everything stops until we repair it | A higher bill, a more difficult setup, and we depend on one provider |

## How we got the costs

Prices are from the official AWS price list for Frankfurt, read on 17 December 2026, for 730 hours a month. They are without tax, data transfer and discounts.

| Option | Part | Per month |
|---|---|---|
| B | t3.medium server, 2 CPUs and 4 GB, $0.048 an hour | $35.04 |
| B | 30 GB disk | $2.86 |
| B | Public address | $3.65 |
| | **Total B** | **$41.55** |
| C | One app container, 1 CPU and 2 GB | $41.45 |
| C | Postgres with a standby copy in a second data centre (db.t4g.small) | $54.02 |
| C | 20 GB for the database | $5.48 |
| C | RabbitMQ, one broker (mq.m7g.medium) | $119.57 |
| C | Load balancer, without the traffic part | $19.71 |
| C | 3 public addresses: 2 for the load balancer, 1 for the app | $10.95 |
| | **Total C** | **$251.18** |

Almost half of option C is RabbitMQ. We could run it in our own container for much less, but then we have to keep it alive ourselves. PayLink can live with a short stop of RabbitMQ, because the events wait in the outbox table and payments go on.

## What we would choose

**For this project: the laptop.** It costs nothing, the TA can see it running, and the brief asks for it.

**For a real company: option C.** PayLink holds customers' money, so the most important thing is the database: automatic backups and a standby copy. With options A and B that work is ours, and we are three people. We think that is worth the extra $210 a month.

Option B is a good step in between, for a test with a few customers. It is the same compose file, so it can be ready quickly. But it is still one machine.

## What we must fix before option C

- **Only one copy of the app may run.** The retry job and the SMS job are written for one copy. With two copies the biller would be asked twice and an SMS could be sent twice. They need a lock first. So today option C gives us a safer database, but not more copies.
- **Real secrets and a real SMS provider.** The admin password is an environment variable now, and the SMS codes are written in the log. The secrets we share with the mock billers have a default value in `docker-compose.yml`, and everybody can read it there. Real billers need real ones.
- **The speed in the cloud.** We measured 90 payments per second on our laptop, with the load test on the same machine. We did not measure in the cloud, so the size of the container is still a guess.
- **Where the data may be stored.** A real wallet company has to ask this before it uses a data centre outside Egypt.

## Source

AWS Price List, region `eu-central-1`: `https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/{service}/current/eu-central-1/index.csv`, for `AmazonEC2`, `AmazonECS`, `AmazonRDS`, `AmazonMQ`, `AWSELB` and `AmazonVPC`.
