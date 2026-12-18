#!/bin/sh
# Cria o .env a partir do .env.example com chave e senhas aleatórias (macOS/Linux).
set -e
cd "$(dirname "$0")/.."
[ -f .env ] && { echo ".env já existe. Apague-o antes."; exit 1; }
pw() { openssl rand -base64 18 | tr '+/=' 'xxx'; }
sed -e "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')|" \
    -e "s|^DB_PASSWORD=.*|DB_PASSWORD=$(pw)|" \
    -e "s|^S3_SECRET_KEY=.*|S3_SECRET_KEY=$(pw)|" \
    -e "s|^RABBITMQ_PASSWORD=.*|RABBITMQ_PASSWORD=$(pw)|" .env.example > .env
echo ".env criado com chave e senhas aleatórias."
