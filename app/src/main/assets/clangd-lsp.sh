#!/bin/bash
set -euo pipefail
export LC_ALL=C
INSTALL_DIR="$HOME/.lsp/clangd"

# Compare actual installed executables inside the same PRoot used by the LSP.
# Do not launch a separate package manager or print anything to stdout in serve mode.
select_binary() {
    local candidate
    while IFS= read -r candidate; do
        if [[ -x "$candidate" ]] && "$candidate" --version >/dev/null 2>&1; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done < <(compgen -G '/usr/bin/clangd-[0-9]*' | grep -E '^/usr/bin/clangd-[0-9]+$' | sort -Vr)
    if [[ -x /usr/bin/clangd ]] && /usr/bin/clangd --version >/dev/null 2>&1; then
        printf '%s\n' /usr/bin/clangd
        return 0
    fi
    return 1
}

if [[ "${1:-}" == --serve ]]; then
    binary="$(select_binary)" || { echo '[xed-clangd 1.2.1] No usable clangd binary; run installer' >&2; exit 127; }
    echo "[xed-clangd 1.2.1] Selected $binary" >&2
    exec "$binary" --background-index --enable-config --fallback-style=LLVM
fi

if [[ "${1:-}" == --diagnose ]]; then
    echo "Sandbox HOME=$HOME"
    cat /etc/os-release
    echo "Architecture: $(dpkg --print-architecture)"
    echo "Installed: $(select_binary || echo none)"
    if binary="$(select_binary)"; then "$binary" --version; fi
    echo 'Available clangd packages:'
    apt-cache pkgnames clangd- | grep -E '^clangd-[0-9]+$' | sort -Vr | while read -r name; do
        apt-cache policy "$name" | head -n 4
    done || true
    exit 0
fi

source "$LOCAL/bin/utils"

install_or_update() {
    info 'Installing or updating clangd language server...'
    apt update
    local package=clangd candidate version binary
    while IFS= read -r candidate; do
        version="$(apt-cache policy "$candidate" | awk '$1 == "Candidate:" {print $2; exit}')"
        if [[ -n "$version" && "$version" != "(none)" ]]; then
            package="$candidate"
            break
        fi
    done < <(apt-cache pkgnames clangd- | grep -E '^clangd-[0-9]+$' | sort -Vr)
    info "Installing package: $package"
    apt install -y "$package"
    binary="$(select_binary)"
    "$binary" --version
    mkdir -p "$INSTALL_DIR"
    printf '%s\n' "/usr/bin/$package" > "$INSTALL_DIR/binary.tmp"
    mv "$INSTALL_DIR/binary.tmp" "$INSTALL_DIR/binary"
    printf '3\n' > "$INSTALL_DIR/installer-revision"
    touch "$INSTALL_DIR/installed"
    info "clangd is ready: $binary"
}

case "${1:-}" in
    --uninstall)
        info 'Uninstalling clangd language server...'
        binary=/usr/bin/clangd
        if [[ -f "$INSTALL_DIR/binary" ]]; then read -r binary < "$INSTALL_DIR/binary"; fi
        if [[ "$binary" =~ ^/usr/bin/clangd(-[0-9]+)?$ ]]; then
            apt remove -y "${binary##*/}"
        fi
        rm -f "$INSTALL_DIR/installed" "$INSTALL_DIR/binary" "$INSTALL_DIR/installer-revision"
        rmdir "$INSTALL_DIR" 2>/dev/null || true
        info 'clangd uninstalled successfully.'
        ;;
    --update|"") install_or_update ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
esac
