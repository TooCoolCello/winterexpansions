#!/usr/bin/env bash
# PostToolUse (Edit|Write|MultiEdit): a change under src/ marks the session dirty for the Stop gate; an edited .java
# file is compiled at once (src/test/ with compileTestJava), and a failure goes back to Claude (exit 2).
cd "$(dirname "$0")/../.." || exit 0

# file_path from the stdin JSON without jq: the first "file_path" key is tool_input's (string values escape their quotes)
f=$(tr -d '\r\n' | grep -o '"file_path"[[:space:]]*:[[:space:]]*"[^"]*"' | head -n 1 |
  sed 's/^"file_path"[[:space:]]*:[[:space:]]*"//; s/"$//; s/\\\\/\\/g; s/\\\//\//g' | tr '\\' '/')
[ -n "$f" ] || exit 0

# repo-relative path; Windows paths compare case-blind (C:/x, c:/x and /c/x are one folder)
lower() { tr 'A-Z' 'a-z'; }
lf=$(printf '%s' "$f" | lower)
rel=
for r in "$(pwd -W 2>/dev/null)" "$(pwd)"; do
  [ -n "$r" ] || continue
  case "$lf" in "$(printf '%s' "$r" | lower)"/*) rel=${f:${#r}+1}; break ;; esac
done
if [ -z "$rel" ]; then
  case "$f" in /* | [A-Za-z]:/*) exit 0 ;; esac   # outside this repo
  rel=${f#./}
fi

case "$rel" in src/*) touch .claude/.dirty ;; esac
case "$rel" in *.java) ;; *) exit 0 ;; esac
task=compileJava
case "$rel" in src/test/*) task=compileTestJava ;; esac
out=$(bash .claude/bin/gb "$task") || { printf '%s\n' "$out" >&2; exit 2; }
exit 0
