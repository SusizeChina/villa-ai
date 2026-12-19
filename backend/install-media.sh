#!/bin/sh
# Probe inside the actual build network. APT still validates Ubuntu archive signatures.
set -eu
arch=$(dpkg --print-architecture)
case "$arch" in
  amd64|i386) official=https://archive.ubuntu.com/ubuntu; archive=ubuntu ;;
  *) official=https://ports.ubuntu.com/ubuntu-ports; archive=ubuntu-ports ;;
esac
work=$(mktemp -d)
# Base image cleanup hooks would discard the BuildKit archive cache after each attempt.
if [ -f /etc/apt/apt.conf.d/docker-clean ]; then mv /etc/apt/apt.conf.d/docker-clean "$work/"; fi
cleanup() {
  if [ -f "$work/docker-clean" ]; then mv "$work/docker-clean" /etc/apt/apt.conf.d/; fi
  rm -rf "$work"
}
trap cleanup EXIT
case "${UBUNTU_MIRROR:-auto}" in
  auto)
    for base in "$official" "https://mirrors.aliyun.com/$archive" "https://mirrors.ustc.edu.cn/$archive"; do
      (
        if seconds=$(curl -fsS --connect-timeout 3 --max-time 6 -o /dev/null -w '%{time_total}' \
          "$base/dists/jammy-security/universe/binary-$arch/Packages.xz"); then
          printf '%s %s\n' "$seconds" "$base" >> "$work/results"
        else
          printf '99 %s\n' "$base" >> "$work/results"
        fi
      ) &
    done
    wait
    LC_ALL=C sort -n "$work/results" | cut -d' ' -f2 > "$work/mirrors" ;;
  https://*) printf '%s\n' "${UBUNTU_MIRROR%/}" "$official" > "$work/mirrors" ;;
  *) echo 'UBUNTU_MIRROR must be auto or an HTTPS Ubuntu archive URL' >&2; exit 2 ;;
esac
apt() {
  apt-get -o Dir::Etc::sourcelist="$work/ubuntu.list" -o Dir::Etc::sourceparts=- \
    -o Acquire::Languages=none -o Acquire::Retries=1 -o Acquire::https::Timeout=12 \
    -o APT::Update::Error-Mode=any -o APT::Keep-Downloaded-Packages=true "$@"
}
for base in $(cat "$work/mirrors"); do
  echo "Using Ubuntu archive $base ($arch)"
  for suite in jammy jammy-updates jammy-security; do
    echo "deb [signed-by=/usr/share/keyrings/ubuntu-archive-keyring.gpg] $base $suite main universe"
  done > "$work/ubuntu.list"
  if apt update -qq && DEBIAN_FRONTEND=noninteractive apt install -qq -y --no-install-recommends ffmpeg espeak-ng fonts-noto-cjk; then
    ffmpeg -version >/dev/null
    espeak-ng -v cmn -w "$work/voice.wav" '中文配音'
    test -s "$work/voice.wav"
    exit 0
  fi
  echo "Ubuntu archive failed: $base, trying next mirror" >&2
done
exit 1
