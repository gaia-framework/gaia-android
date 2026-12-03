#!/usr/bin/env bash
set -euo pipefail

mapping_path="${1:-app/build/outputs/mapping/productionRelease/mapping.txt}"
if [[ ! -f "$mapping_path" ]]; then
  echo "Proto/R8 verification mapping was not found: $mapping_path" >&2
  exit 1
fi

awk '
  /^com\.gaiaframework\.gaia\.core\.data\.proto\..+ -> / {
    in_proto_class = 1
    next
  }

  /^[^[:space:]#]/ {
    in_proto_class = 0
  }

  in_proto_class && /^    [^:()]+ [A-Za-z0-9_$]+_ -> [A-Za-z0-9_$]+$/ {
    mapping = $0
    sub(/^[[:space:]]+/, "", mapping)
    split(mapping, sides, " -> ")
    original = sides[1]
    sub(/^.* /, "", original)
    obfuscated = sides[2]
    checked += 1

    if (original != obfuscated) {
      print "R8 renamed protobuf field " original " to " obfuscated "." > "/dev/stderr"
      failed = 1
    }
  }

  END {
    if (checked == 0) {
      print "No generated protobuf fields were found in the R8 mapping." > "/dev/stderr"
      exit 1
    }
    if (failed) {
      print "Generated protobuf field names must remain stable for protobuf-lite reflection." > "/dev/stderr"
      exit 1
    }
    print "Verified " checked " generated protobuf field names in the R8 mapping."
  }
' "$mapping_path"
