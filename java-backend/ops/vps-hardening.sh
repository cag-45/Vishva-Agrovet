#!/bin/bash
set -euo pipefail

# Ubuntu 24.04 VPS baseline hardening script for Vishva Agrovet
echo "[1/5] Updating packages & enabling unattended security upgrades..."
apt-get update -y && apt-get upgrade -y
apt-get install -y ufw fail2ban unattended-upgrades rclone

echo "[2/5] Configuring UFW firewall (only SSH 22, HTTP 80, HTTPS 443)..."
ufw default deny incoming
ufw default allow outgoing
ufw allow 22/tcp
ufw allow 80/tcp
ufw allow 443/tcp
ufw --force enable

echo "[3/5] Enabling fail2ban for SSH brute-force protection..."
systemctl enable fail2ban
systemctl restart fail2ban

echo "[4/5] Hardening SSH (disable root login & password auth)..."
if [ -f /etc/ssh/sshd_config ]; then
  sed -i 's/^#*PermitRootLogin.*/PermitRootLogin no/' /etc/ssh/sshd_config
  sed -i 's/^#*PasswordAuthentication.*/PasswordAuthentication no/' /etc/ssh/sshd_config
  systemctl reload ssh || systemctl reload sshd || true
fi

echo "[5/5] Securing .env file permissions (chmod 600) if present..."
if [ -f .env ]; then
  chmod 600 .env
fi

echo "VPS hardening complete. Verify SSH key login in a NEW terminal before closing this session!"
