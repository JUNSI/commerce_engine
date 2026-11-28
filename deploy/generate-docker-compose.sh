#!/bin/bash
set -e

OUT="docker-compose.apps.yml"

cat > "$OUT" <<'HEADER'
version: "3.9"

networks:
  commerce-engine:
    external: true

services:
HEADER

for dir in ../services/*/ ../adapters/*/ ../bff/*/; do
  [ -d "$dir" ] || continue
  mod=$(basename "$dir")
  app_yml="$dir/src/main/resources/application.yml"
  dev_yml="$dir/src/main/resources/application-dev.yml"
  
  yml="$app_yml"
  [ -f "$yml" ] || yml="$dev_yml"
  [ -f "$yml" ] || continue

  # extract port
  port=$(grep -E '^server:|^  port:' "$yml" 2>/dev/null | grep 'port:' | head -1 | sed 's/.*://' | tr -d ' ')
  port=${port:-8080}

  # use container port = original port, host port = original port (assumes no conflict)
  # grpc port if any
  grpc_port=$(grep -E 'grpc:|server:' "$yml" 2>/dev/null | grep -A1 'grpc:' | grep 'port:' | head -1 | sed 's/.*://' | tr -d ' ')

  cat >> "$OUT" <<EOF
  ${mod}:
    image: deepcommerce/${mod}:0.1.0-SNAPSHOT
    container_name: ce-${mod}
    ports:
      - "${port}:${port}"
EOF

  if [ -n "$grpc_port" ] && [ "$grpc_port" != "$port" ]; then
    echo "      - \"${grpc_port}:${grpc_port}\"" >> "$OUT"
  fi

  cat >> "$OUT" <<EOF
    environment:
      - SPRING_PROFILES_ACTIVE=dev
      - SERVER_PORT=${port}
      - MYSQL_HOST=ce-mysql
      - RABBITMQ_HOST=ce-rabbitmq
      - REDIS_HOST=ce-redis
    networks:
      - commerce-engine
    depends_on:
      - ce-mysql
      - ce-rabbitmq
      - ce-redis
      - ce-mongo
      - ce-es

EOF

done

echo "Generated $OUT with $(grep -c 'image: deepcommerce' "$OUT") services"
