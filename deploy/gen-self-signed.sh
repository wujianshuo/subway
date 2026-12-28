#!/usr/bin/env bash
# 本地或内网试点环境使用自签证书；正式对外发布请改用受信任证书。
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p nginx/certs
if [ -f nginx/certs/fullchain.pem ]; then
  echo "已存在 nginx/certs/fullchain.pem，如需重新签发请先删除该文件。"
  exit 0
fi
openssl req -x509 -newkey rsa:2048 -nodes -days 825 \
  -keyout nginx/certs/privkey.pem -out nginx/certs/fullchain.pem \
  -subj "/C=CN/ST=Guangdong/L=Guangzhou/O=Metro2Toilet/CN=localhost" \
  -addext "subjectAltName=DNS:localhost,IP:127.0.0.1"
chmod 600 nginx/certs/privkey.pem
echo "已生成自签证书：deploy/nginx/certs/"
