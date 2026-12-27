#!/bin/bash
# Publishes a version of MusicPlayer on its GitHub page, where the tablets fetch it by themselves.
#
#   tools/release.sh notes.txt            builds and checks everything, shows what would go out, and stops
#   tools/release.sh notes.txt --publish  the same, then publishes it (only when the user has said so)
#   … --trial                             as a pre-release: tablets don't take it
#
# notes.txt: what's new, one plain sentence a line; staff see it on the tablet.
set -euo pipefail
cd "$(dirname "$0")/.."

repo="greeeny101/music-player"
signer="CN=MusicPlayer, O=greeeny101"
page="https://github.com/$repo"
sdk="$HOME/Library/Android/sdk"
tools="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
keep="$HOME/MusicPlayer-releases" # every version's app file and mapping.txt (to read crash reports)
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"

fail() { echo "STOPPED: $*" >&2; exit 1; }

notes="${1:-}"; shift || true
publish=no; trial=no
for arg in "$@"; do
  case "$arg" in
    --publish) publish=yes ;;
    --trial) trial=yes ;;
    *) fail "unknown option $arg" ;;
  esac
done
[ -s "$notes" ] || fail "give a file with what's new, one sentence a line"
grep -q '[^[:space:]]' "$notes" || fail "$notes has nothing in it"

[ -z "$(git status --porcelain)" ] || fail "there are changes that aren't committed"
commit="$(git rev-parse HEAD)"

echo "Building and testing…"
./gradlew -q testDebugUnitTest assembleRelease
apk="app/build/outputs/apk/release/app-release.apk"
[ -f "$apk" ] || fail "no signed app file: is the release key set up in ~/.gradle/gradle.properties?"

"$tools/apksigner" verify --print-certs "$apk" 2>/dev/null | grep "certificate DN: $signer\$" >/dev/null || fail "the app file isn't signed with MusicPlayer's key"
badging="$("$tools/aapt2" dump badging "$apk")"
code="$(sed -n "s/^package:.* versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")"
name="$(sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p" <<<"$badging")"
grep -q "^package: name='io.github.greeeny101.musicplayer'" <<<"$badging" || fail "the app file is another app"
grep -q "application-debuggable" <<<"$badging" && fail "the app file is a debug build"
case "$name" in *test*) fail "$name is a test version" ;; esac
# A build made for trying updates would look for them on the Mac.
unzip -p "$apk" 'classes*.dex' | grep -a "$page" >/dev/null || fail "the app file doesn't fetch updates from $page"

tag="v$name"
file="MusicPlayer-$name.apk"
git rev-parse -q --verify "refs/tags/$tag" >/dev/null && fail "$tag exists already: give this version another name and number"
newest="$(mktemp)"
answer="$(curl -sSL -o "$newest" -w '%{http_code}' "$page/releases/latest/download/update.json")" || fail "GitHub couldn't be reached"
case "$answer" in
  200) last="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["versionCode"])' "$newest")" ;;
  404) last=0 ;; # nothing published yet
  *) fail "GitHub answered $answer" ;;
esac
rm -f "$newest"
[ "$code" -gt "$last" ] || fail "its number is $code, but $last is already published: tablets only take a higher one"

out="$keep/$name"
mkdir -p "$out"
cp "$apk" "$out/$file"
cp app/build/outputs/mapping/release/mapping.txt "$out/mapping.txt"
python3 - "$out" "$file" "$code" "$name" "$tag" "$notes" <<'PY'
import hashlib, json, pathlib, sys
out, file, code, name, tag, notes = sys.argv[1:]
data = (pathlib.Path(out) / file).read_bytes()
info = {
    "versionCode": int(code), "versionName": name, "tag": tag, "apk": file,
    "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
    "notes": [line.strip() for line in open(notes, encoding="utf-8") if line.strip()],
}
(pathlib.Path(out) / "update.json").write_text(json.dumps(info, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
PY

echo
echo "Version:   $name ($code), after $last"
echo "Commit:    $(git log -1 --format='%h %s')"
echo "App file:  $out/$file ($(($(stat -f %z "$out/$file") / 1024)) KB)"
echo "Tablets:   $([ $trial = yes ] && echo "don't take it (a trial)" || echo "take it by themselves")"
echo "What's new:"
sed 's/^/  - /' "$notes"
echo

if [ $publish = no ]; then
  echo "Nothing has been published. To publish it, run this again with --publish."
  exit 0
fi

command -v gh >/dev/null || fail "GitHub's gh tool isn't installed"
gh auth status >/dev/null 2>&1 || fail "gh isn't signed in: run gh auth login"
git tag -a "$tag" -m "MusicPlayer $name" "$commit"
git push origin "refs/tags/$tag" || { git tag -d "$tag"; fail "the tag couldn't be pushed"; }
extra=(); [ $trial = yes ] && extra=(--prerelease)
# As a draft until both files are up, so a tablet never sees half a release.
gh release create "$tag" "$out/$file" "$out/update.json" --repo "$repo" --verify-tag --draft \
  --title "MusicPlayer $name" --notes-file "$notes" ${extra[@]+"${extra[@]}"}
if [ $trial = yes ]; then
  gh release edit "$tag" --repo "$repo" --draft=false --prerelease
else
  gh release edit "$tag" --repo "$repo" --draft=false --latest
  # GitHub can take up to a minute to show a new release at this address.
  seen=nothing
  for _ in 1 2 3 4 5 6 7 8 9; do
    seen="$(curl -fsSL "$page/releases/latest/download/update.json" 2>/dev/null | python3 -c 'import json,sys; print(json.load(sys.stdin)["versionCode"])' 2>/dev/null)" || seen=nothing
    [ "$seen" = "$code" ] && break
    sleep 10
  done
  [ "$seen" = "$code" ] || fail "published, but after 90 seconds tablets would still see $seen"
fi
echo "Published: $page/releases/tag/$tag"
