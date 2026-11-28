#!/bin/bash
set -euo pipefail

source "$LOCAL/bin/utils"
INSTALL_DIR="$HOME/.lsp/clangd"

install_or_update() {
    info 'Installing or updating clangd language server...'
    apt update
    apt install -y clangd
    /usr/bin/clangd --version
    mkdir -p "$INSTALL_DIR"
    touch "$INSTALL_DIR/installed"
    info 'clangd is ready.'
}

case "${1:-}" in
    --uninstall)
        info 'Uninstalling clangd language server...'
        apt remove -y clangd
        rm -f "$INSTALL_DIR/installed"
        rmdir "$INSTALL_DIR" 2>/dev/null || true
        info 'clangd uninstalled successfully.'
        ;;
    --update|"") install_or_update ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
esac
