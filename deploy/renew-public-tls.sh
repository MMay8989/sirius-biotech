#!/bin/sh
set -eu
cd /opt/sirius-biotech
docker run --rm -p 80:80 -v /opt/sirius-biotech/letsencrypt:/etc/letsencrypt certbot/certbot:v5.4.0 renew --quiet
docker compose -f compose.cloud.yaml --env-file .env exec -T proxy nginx -t
docker compose -f compose.cloud.yaml --env-file .env exec -T proxy nginx -s reload
