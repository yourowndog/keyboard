#!/usr/bin/env bash
# Install or update the nightly learning timer on Titan, as sam (no sudo):
#   tools/personal_model/install.sh
set -euo pipefail
SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
install -d "$HOME/.config/systemd/user"
install -m 644 "$SRC"/systemd/omniboard-nightly.{service,timer} "$HOME/.config/systemd/user/"
systemctl --user daemon-reload
systemctl --user enable --now omniboard-nightly.timer
systemctl --user list-timers omniboard-nightly.timer --no-pager
