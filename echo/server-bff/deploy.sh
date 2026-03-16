#!/bin/bash
# BFF 部署脚本
# 用法: ./deploy.sh <ssh-host>
# 例: ./deploy.sh rainyun  或  ./deploy.sh kangracknerd

set -e
HOST=${1:?Usage: ./deploy.sh <ssh-host>}

REMOTE_DIR="/root/bff"
echo "==> 上传文件到 $HOST:$REMOTE_DIR ..."

# 确保 JAR 存在
[ -f build/libs/server-bff-all.jar ] || { echo "请先执行: gradle buildFatJar"; exit 1; }

# 上传
scp build/libs/server-bff-all.jar "$HOST:/tmp/"
scp Dockerfile docker-compose.yml .env "$HOST:/tmp/"

echo "==> 在服务器上部署..."
ssh "$HOST" "
  mkdir -p $REMOTE_DIR
  cp /tmp/server-bff-all.jar $REMOTE_DIR/build/libs/ 2>/dev/null || mkdir -p $REMOTE_DIR/build/libs && cp /tmp/server-bff-all.jar $REMOTE_DIR/build/libs/
  cp /tmp/Dockerfile /tmp/docker-compose.yml /tmp/.env $REMOTE_DIR/
  cd $REMOTE_DIR
  docker compose down 2>/dev/null || true
  docker compose up -d --build
  sleep 5
  docker compose ps
  echo ''
  echo '==> 验证 BFF 健康...'
  curl -s http://localhost:8080/api/v1/user/register -H 'Content-Type: application/json' -d '{\"device_id\":\"deploy-test\"}' | head -c 200
  echo ''
"

echo "==> 部署完成。BFF 监听 8080 端口。"
