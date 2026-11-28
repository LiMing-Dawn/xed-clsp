#!/bin/bash
set -euo pipefail
export LC_ALL=C
INSTALL_DIR="$HOME/.lsp/limingdawn-clangd"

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

# Keep interactive AST work responsive on mobile devices. MemAvailable is
# a host-wide heuristic, not a guarantee about the Android process limit.
runtime_profile() {
    local cores="$1" available="$2" workers pch=disk
    [[ "$cores" =~ ^[1-9][0-9]{0,3}$ ]] || cores=2
    [[ "$available" =~ ^[0-9]{1,12}$ ]] || available=0
    workers=$(( cores < 4 ? cores : 4 ))
    if (( available < 1048576 && workers > 2 )); then workers=2; fi
    if (( available >= 2097152 )); then pch=memory; fi
    printf '%s %s\n' "$workers" "$pch"
}

# Deterministic test entry point; does not start clangd or touch the sandbox.
if [[ "${1:-}" == --runtime-profile ]]; then
    runtime_profile "${2:-2}" "${3:-0}"
    exit 0
fi

if [[ "${1:-}" == --serve ]]; then
    binary="$(select_binary)" || { echo '[limingdawn-clangd 1.4.5] No usable clangd binary; run installer' >&2; exit 127; }
    echo "[limingdawn-clangd 1.4.5] Selected $binary" >&2
    # Use only LSP-supplied compile flags, never on-disk compilation databases.
    cores="$(nproc 2>/dev/null || echo 2)"
    available="$(awk '$1 == "MemAvailable:" {print $2; exit}' /proc/meminfo 2>/dev/null || true)"
    read -r workers pch < <(runtime_profile "$cores" "$available")
    echo "[limingdawn-clangd] Performance profile: workers=$workers pch=$pch available_kib=${available:-unknown}" >&2
    exec "$binary" --compile_args_from=lsp --background-index \
        --background-index-priority=background -j="$workers" --pch-storage="$pch" \
        --completion-parse=auto --enable-config --fallback-style=LLVM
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
    local package=clangd candidate version binary compiler compiler_version
    while IFS= read -r candidate; do
        version="$(apt-cache policy "$candidate" | awk '$1 == "Candidate:" {print $2; exit}')"
        if [[ -n "$version" && "$version" != "(none)" ]]; then
            package="$candidate"
            break
        fi
    done < <(apt-cache pkgnames clangd- | grep -E '^clangd-[0-9]+$' | sort -Vr)
    # clangd alone does not guarantee libc and C++ development headers.
    # Install the matching Ubuntu compiler, not a guessed Android toolchain.
    compiler="${package/clangd/clang}"
    compiler_version="$(apt-cache policy "$compiler" | awk '$1 == "Candidate:" {print $2; exit}')"
    if [[ -z "$compiler_version" || "$compiler_version" == "(none)" ]]; then
        compiler=clang
    fi
    info "Installing packages: $package $compiler libc6-dev libstdc++-dev (via compiler dependencies)"
    apt install -y "$package" "$compiler" libc6-dev
    binary="$(select_binary)"
    "$binary" --version
    # Test host standard headers separately from Android project headers.
    if ! printf '#include <stdio.h>\n#include <vector>\n' | "$compiler" -x c++ -fsyntax-only -; then
        echo 'C/C++ standard header probe failed; check the sandbox compiler/sysroot.' >&2
        exit 1
    fi
    mkdir -p "$INSTALL_DIR"
    printf '%s\n' "/usr/bin/$package" > "$INSTALL_DIR/binary.tmp"
    mv "$INSTALL_DIR/binary.tmp" "$INSTALL_DIR/binary"
    printf '4\n' > "$INSTALL_DIR/installer-revision"
    touch "$INSTALL_DIR/installed"
    info "clangd is ready: $binary"
}

case "${1:-}" in
    --uninstall)
        info 'Uninstalling clangd language server...'
        # The Ubuntu apt packages are shared with other extensions. Do not remove them.
        rm -f "$INSTALL_DIR/installed" "$INSTALL_DIR/binary" "$INSTALL_DIR/installer-revision"
        rmdir "$INSTALL_DIR" 2>/dev/null || true
        info 'Extension registration removed; shared clangd packages retained.'
        ;;
    --update|"") install_or_update ;;
    *) echo "Unknown argument: $1" >&2; exit 2 ;;
esac
