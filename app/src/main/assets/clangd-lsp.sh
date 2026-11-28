#!/bin/bash
set -euo pipefail

source "$LOCAL/bin/utils"
INSTALL_DIR="$HOME/.lsp/clangd"

install_or_update() {
    info 'Installing or updating clangd language server...'
    apt update
    # Use only packages available from the sandbox's configured repositories.
    # Ubuntu's unversioned clangd package can lag behind the newest packaged LLVM.
    package=clangd
    while IFS= read -r candidate; do
        if apt-cache policy "$candidate" | grep -Eq 'Candidate: [^ (]'; then
            package="$candidate"
            break
        fi
    done < <(apt-cache pkgnames clangd- | grep -E '^clangd-[0-9]+$' | sort -Vr)
    apt install -y "$package"
    binary="/usr/bin/$package"
    "$binary" --version
    mkdir -p "$INSTALL_DIR"
    printf '%s\n' "$binary" > "$INSTALL_DIR/binary.tmp"
    mv "$INSTALL_DIR/binary.tmp" "$INSTALL_DIR/binary"
    touch "$INSTALL_DIR/installed"
    info "clangd is ready: $binary"
}

case "${1:-}" in
    --uninstall)
        info 'Uninstalling clangd language server...'
        binary=/usr/bin/clangd
        if [[ -f "$INSTALL_DIR/binary" ]]; then
            read -r binary < "$INSTALL_DIR/binary"
        fi
        if [[ "$binary" =~ ^/usr/bin/clangd(-[0-9]+)?$ ]]; then
            apt remove -y "${binary##*/}"
        fi
        rm -f "$INSTALL_DIR/installed" "$INSTALL_DIR/binary"
        rmdir "$INSTALL_DIR" 2>/dev/null || true
        info 'clangd uninstalled successfully.'
        ;;
    --update|"") install_or_update ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
esac
