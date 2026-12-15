#!/bin/sh
# Reads a crash report from the admin dashboard ("Awarie", docs/crash-reporting.md in the meta-repo).
#
#   scripts/retrace-crash.sh <trace file> <versionName | mapping file>
#       De-obfuscates a release stack trace or ANR dump with R8's retrace and the release's mapping
#       (../apk/RecipeDealer-<versionName>-mapping.txt, kept by the release-apk skill). Debug traces need no retrace.
#   scripts/retrace-crash.sh --tombstone <base64 file>
#       Decodes a native crash's tombstone (protobuf, Android 12+; gzipped from app 2.8.2) into readable fields, like `protoc --decode_raw`:
#       field numbers, nested messages and strings (signal, abort message, threads, frames with function names).
#
# Retrace comes from the Android Gradle Plugin's builder jar in the Gradle cache (no cmdline-tools needed);
# RETRACE_JAR overrides it.
set -eu

here=$(cd "$(dirname "$0")" && pwd)

if [ "${1:-}" = "--tombstone" ]; then
    [ $# -eq 2 ] || { echo "usage: $0 --tombstone <base64 file>" >&2; exit 2; }
    exec python3 -I - "$2" <<'EOF'
import base64, sys

def varint(b, i):
    shift = value = 0
    while True:
        byte = b[i]; i += 1
        value |= (byte & 0x7F) << shift
        if byte < 0x80:
            return value, i
        shift += 7

def message(b):
    """Fields of b if it parses completely as a protobuf message, else None."""
    i, out = 0, []
    try:
        while i < len(b):
            key, i = varint(b, i)
            field, wire = key >> 3, key & 7
            if field == 0:
                return None
            if wire == 0:
                value, i = varint(b, i)
            elif wire == 1:
                value, i = int.from_bytes(b[i:i + 8], 'little'), i + 8
            elif wire == 5:
                value, i = int.from_bytes(b[i:i + 4], 'little'), i + 4
            elif wire == 2:
                n, i = varint(b, i)
                value, i = b[i:i + n], i + n
                if i > len(b):
                    return None
            else:
                return None
            out.append((field, wire, value))
    except IndexError:
        return None
    return out

def text(v):
    try:
        s = v.decode('utf-8')
    except UnicodeDecodeError:
        return None
    return s if s and all(c.isprintable() or c in '\n\t' for c in s) else None

def show(fields, depth=0):
    pad = '  ' * depth
    for field, wire, value in fields:
        if wire != 2:
            print(f'{pad}{field}: {value}')
            continue
        s = text(value)
        nested = None if s is not None and len(s) > 0 else message(value)
        if nested:
            print(f'{pad}{field} {{')
            show(nested, depth + 1)
            print(f'{pad}}}')
        elif s is not None:
            print(f'{pad}{field}: {s!r}')
        else:
            print(f'{pad}{field}: <{len(value)} bytes>')

raw = base64.b64decode(open(sys.argv[1], 'rb').read().strip())
if raw[:2] == b'\x1f\x8b':  # gzipped by the app from 2.8.2
    import gzip
    raw = gzip.decompress(raw)
fields = message(raw)
if fields is None:
    sys.exit('not a protobuf message (is the file the base64 from the dashboard?)')
show(fields)
EOF
fi

[ $# -eq 2 ] || { echo "usage: $0 <trace file> <versionName | mapping file>   or   $0 --tombstone <base64 file>" >&2; exit 2; }
trace=$1
if [ -f "$2" ]; then
    mapping=$2
else
    mapping="$here/../../apk/RecipeDealer-$2-mapping.txt"
fi
[ -f "$trace" ] || { echo "no trace file: $trace" >&2; exit 1; }
[ -f "$mapping" ] || { echo "no mapping: $mapping (release-apk keeps it next to the APK)" >&2; exit 1; }

jar=${RETRACE_JAR:-}
if [ -z "$jar" ]; then
    # the newest Android Gradle Plugin builder jar carries R8 and its retrace
    jar=$(find "$HOME/.gradle/caches/modules-2/files-2.1/com.android.tools.build/builder" -name 'builder-*.jar' \
        ! -name '*-sources.jar' 2>/dev/null | sort -V | tail -1)
fi
[ -n "$jar" ] && [ -f "$jar" ] || { echo "R8 not found: build the app once (Gradle cache) or set RETRACE_JAR" >&2; exit 1; }

exec java -cp "$jar" com.android.tools.r8.retrace.Retrace "$mapping" "$trace"
