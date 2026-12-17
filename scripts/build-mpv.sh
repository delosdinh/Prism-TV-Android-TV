#!/usr/bin/env bash
# Builds libmpv for Prism TV's second player (player/MpvEngine.kt: what plays a video Media3 can't), for one processor:
#   scripts/build-mpv.sh arm64-v8a | armeabi-v7a | x86_64 | x86   (CI, with Android's NDK)
#   scripts/build-mpv.sh host                                 (this computer, to try the build without the NDK)
# into $MPV_OUT/<abi> (default $RUNNER_TEMP/prism-mpv/out/<abi>): lib/ holds libmpv.so and FFmpeg's shared libraries,
# include/ their headers. scripts/build-mpv-glue.sh then puts them in the APK with the app's glue.
#
# Every part is LGPL or more liberal (FFmpeg without --enable-gpl, mpv with -Dgpl=false):
# - mpv 0.41 with -Dgpl=false (LGPL 2.1+; its Copyright file lists what that leaves out: X11, OSS, VDPAU, DVD, CD,
#   DVB, JACK, caca, none of which Android has);
# - FFmpeg 8.0 without --enable-gpl, with mbedTLS for https (Apache 2.0, so FFmpeg is LGPL 3 as a whole);
# - libass (ISC), FreeType (FreeType licence), FriBidi (LGPL 2.1), HarfBuzz (MIT), libplacebo (LGPL 2.1),
#   fast_float (MIT), all linked into libmpv.so; FFmpeg stays shared, so each library can be swapped as the LGPL asks.
# The sources are Ubuntu's source packages (apt checks them against the archive's signed lists; ffmpeg.org and GitHub
# archives are not reachable from every runner), the same way scripts/build-ac3.sh gets FFmpeg.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$PWD"
ABI="${1:?which processor: arm64-v8a, armeabi-v7a, x86_64, x86 or host}"
WORK="${MPV_WORK:-${RUNNER_TEMP:-/tmp}/prism-mpv}"
SRC="${MPV_SRC:-$WORK/src}"
OUT="${MPV_OUT:-$WORK/out}/$ABI"
API=30
JOBS="$(nproc)"
PACKAGES="mbedtls ffmpeg freetype fribidi harfbuzz libass fast-float libplacebo mpv"
B="$WORK/build-$ABI"
P="$WORK/prefix-$ABI"
rm -rf "$B" "$P" "$OUT"
mkdir -p "$SRC" "$B" "$P/lib/pkgconfig" "$P/include" "$OUT"

say() { echo "== $(date -u +%H:%M:%S) $*"; }
# the unpacked source of a package (Ubuntu names its folders <package>-<version>)
src() { local d; d="$(ls -d "$SRC/$1"-[0-9]*/ 2>/dev/null | head -1)"; [ -n "$d" ] || { echo "no source for $1"; exit 1; }; echo "${d%/}"; }
# a step's own log, and its end when it fails
run() { local name="$1"; shift; "$@" >"$B/$name.log" 2>&1 || { echo "!! $name failed:"; tail -60 "$B/$name.log"; exit 1; }; }

# --- tools and sources -------------------------------------------------------------------------------------------
if [ "$ABI" != host ]; then
  missing=""
  for t in meson ninja nasm cmake pkg-config; do command -v "$t" >/dev/null || missing=1; done
  python3 -c 'import jinja2, glad' 2>/dev/null || missing=1
  if [ -n "$missing" ]; then
    say "tools"
    sudo apt-get install -y -q --no-install-recommends meson ninja-build nasm cmake pkgconf python3-jinja2 \
      python3-glad dpkg-dev >/dev/null
  fi
fi
if ! ls -d "$SRC"/mpv-[0-9]*/ >/dev/null 2>&1; then
  say "sources"
  CODENAME="$(. /etc/os-release && echo "$VERSION_CODENAME")"
  {
    for pocket in "" -updates -security; do
      echo "deb-src http://archive.ubuntu.com/ubuntu ${CODENAME}${pocket} main universe"
    done
  } | sudo tee /etc/apt/sources.list.d/prism-ffmpeg-src.list >/dev/null
  sudo apt-get update -q >/dev/null
  (cd "$SRC" && apt-get source -q $PACKAGES >/dev/null)
fi
for p in $PACKAGES; do echo "$p: $(basename "$(src "$p")")"; done

# --- the compilers ---------------------------------------------------------------------------------------------
if [ "$ABI" = host ]; then
  CC="${CC:-cc}"; CXX="${CXX:-c++}"; AR=ar; NM=nm; RANLIB=ranlib; STRIP=strip
  CXXLIB="-lstdc++"
  CROSS=()
  export PKG_CONFIG_PATH="$P/lib/pkgconfig"
else
  NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}}"
  [ -n "$NDK" ] && [ -d "$NDK" ] || { echo "no Android NDK found"; exit 1; }
  echo "NDK: $NDK"
  TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
  case "$ABI" in
    arm64-v8a) T=aarch64-linux-android$API; FAMILY=aarch64; CPU=armv8-a; FFARCH=aarch64; FFMORE=(); ASS_ASM=enabled ;;
    # 32-bit ARM boxes: NEON (every Android TV box has it), as mpv-android builds it
    armeabi-v7a) T=armv7a-linux-androideabi$API; FAMILY=arm; CPU=armv7-a; FFARCH=arm
      FFMORE=(--enable-neon --extra-cflags="-mfpu=neon"); ASS_ASM=disabled ;;
    # 64-bit x86 (rare boxes and emulators): no assembly needed
    x86_64) T=x86_64-linux-android$API; FAMILY=x86_64; CPU=x86-64; FFARCH=x86_64; FFMORE=(--disable-x86asm); ASS_ASM=disabled ;;
    # 32-bit x86: the emulators CI takes its pictures on (debug builds only); no assembly at all (Android refuses the
    # text relocations FFmpeg's 32-bit x86 assembly needs)
    x86) T=i686-linux-android$API; FAMILY=x86; CPU=i686; FFARCH=x86; FFMORE=(--disable-asm); ASS_ASM=disabled ;;
    *) echo "unknown processor $ABI"; exit 1 ;;
  esac
  CC="$TC/bin/$T-clang"; CXX="$TC/bin/$T-clang++"
  AR="$TC/bin/llvm-ar"; NM="$TC/bin/llvm-nm"; RANLIB="$TC/bin/llvm-ranlib"; STRIP="$TC/bin/llvm-strip"
  # C++ parts (HarfBuzz, libplacebo) carry their own copy of libc++ inside libmpv.so: nothing else to ship. What the
  # static libraries hold stays inside libmpv.so too (--exclude-libs): the app's other libass (libass.so, for Media3's
  # subtitles) and this one never meet.
  CXXLIB="-lc++_static -lc++abi"
  export PKG_CONFIG_LIBDIR="$P/lib/pkgconfig"
  unset PKG_CONFIG_PATH
  cat >"$B/cross.txt" <<EOF
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$AR'
nm = '$NM'
strip = '$STRIP'
pkg-config = 'pkg-config'
[built-in options]
c_link_args = ['-Wl,-z,max-page-size=16384', '-Wl,--exclude-libs,ALL']
cpp_link_args = ['-Wl,-z,max-page-size=16384', '-Wl,--exclude-libs,ALL']
[properties]
pkg_config_libdir = ['$P/lib/pkgconfig']
[host_machine]
system = 'android'
cpu_family = '$FAMILY'
cpu = '$FAMILY'
endian = 'little'
EOF
  CROSS=(--cross-file "$B/cross.txt")
fi
MESON=(--prefix "$P" --libdir lib --buildtype release --default-library static --wrap-mode nodownload -Db_staticpic=true)

# Static libraries' own needs (Libs.private, Requires.private) are moved into what pkg-config always gives, so libmpv.so
# links every one of them (meson asks pkg-config without --static). FFmpeg's own files are left as they are.
flatten() {
  local f
  for f in "$P"/lib/pkgconfig/*.pc; do
    case "$(basename "$f")" in libav*|libsw*) continue ;; esac
    python3 - "$f" "$@" <<'PY'
import sys
path, extra = sys.argv[1], " ".join(sys.argv[2:])
lines = open(path).read().splitlines()
libs_private = [l.split(":", 1)[1].strip() for l in lines if l.startswith("Libs.private:")]
req_private = [l.split(":", 1)[1].strip() for l in lines if l.startswith("Requires.private:")]
out = []
for l in lines:
    if l.startswith("Libs.private:") or l.startswith("Requires.private:"):
        continue
    if l.startswith("Libs:"):
        l = " ".join([l] + libs_private + ([extra] if extra else []))
    if l.startswith("Requires:") and req_private:
        l = l.rstrip() + (", " if l.split(":", 1)[1].strip() else " ") + ", ".join(req_private)
        req_private = []
    out.append(l)
if req_private:
    out.append("Requires: " + ", ".join(req_private))
open(path, "w").write("\n".join(out) + "\n")
PY
  done
}

# --- mbedTLS (https for FFmpeg) ----------------------------------------------------------------------------------
say "mbedtls"
S="$(src mbedtls)"
CMAKE_ANDROID=()
[ "$ABI" = host ] || CMAKE_ANDROID=(-DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM="android-$API")
run mbedtls-configure cmake -S "$S" -B "$B/mbedtls" -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$P" \
  -DCMAKE_INSTALL_LIBDIR=lib -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DENABLE_TESTING=OFF -DENABLE_PROGRAMS=OFF \
  -DUSE_SHARED_MBEDTLS_LIBRARY=OFF -DUSE_STATIC_MBEDTLS_LIBRARY=ON -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
  -DGEN_FILES=OFF -DMBEDTLS_FATAL_WARNINGS=OFF "${CMAKE_ANDROID[@]}"
run mbedtls-build cmake --build "$B/mbedtls" -j "$JOBS"
run mbedtls-install cmake --install "$B/mbedtls"
ls "$P"/lib/libmbed*.a

# --- FreeType, HarfBuzz, FriBidi, libass (subtitles) ---------------------------------------------------------------
say "freetype"
run freetype-setup meson setup "$B/freetype" "$(src freetype)" "${CROSS[@]}" "${MESON[@]}" \
  -Dbrotli=disabled -Dbzip2=disabled -Dharfbuzz=disabled -Dpng=disabled -Dzlib=internal -Dtests=disabled
run freetype-build ninja -C "$B/freetype" install
flatten
say "harfbuzz"
run harfbuzz-setup meson setup "$B/harfbuzz" "$(src harfbuzz)" "${CROSS[@]}" "${MESON[@]}" --auto-features=disabled \
  -Dfreetype=enabled -Dtests=disabled -Ddocs=disabled -Dutilities=disabled -Dbenchmark=disabled -Dintrospection=disabled
run harfbuzz-build ninja -C "$B/harfbuzz" install
flatten "$CXXLIB"
say "fribidi"
run fribidi-setup meson setup "$B/fribidi" "$(src fribidi)" "${CROSS[@]}" "${MESON[@]}" \
  -Ddeprecated=false -Ddocs=false -Dbin=false -Dtests=false
run fribidi-build ninja -C "$B/fribidi" install
flatten
say "libass"
run libass-setup meson setup "$B/libass" "$(src libass)" "${CROSS[@]}" "${MESON[@]}" --auto-features=disabled \
  -Dasm="${ASS_ASM:-disabled}" -Drequire-system-font-provider=false -Dtest=disabled -Dcompare=disabled \
  -Dprofile=disabled -Dfuzz=disabled -Dcheckasm=disabled
run libass-build ninja -C "$B/libass" install
flatten

# --- libplacebo (mpv's renderer), OpenGL ES only --------------------------------------------------------------------
say "libplacebo"
S="$(src libplacebo)"
# libc++ has no std::from_chars for floats: libplacebo then uses fast_float, which it looks for in 3rdparty/
mkdir -p "$S/3rdparty/fast_float"
rm -rf "$S/3rdparty/fast_float/include"
cp -r "$(src fast-float)/include" "$S/3rdparty/fast_float/include"
run libplacebo-setup meson setup "$B/libplacebo" "$S" "${CROSS[@]}" "${MESON[@]}" -Dvulkan=disabled -Dopengl=enabled \
  -Dgl-proc-addr=enabled -Dd3d11=disabled -Dglslang=disabled -Dshaderc=disabled -Dlcms=disabled -Ddovi=enabled \
  -Dlibdovi=disabled -Ddemos=false -Dtests=false -Dunwind=disabled -Dxxhash=disabled
run libplacebo-build ninja -C "$B/libplacebo" install
flatten "$CXXLIB"

# --- FFmpeg (shared, LGPL) ----------------------------------------------------------------------------------------
say "ffmpeg"
S="$(src ffmpeg)"
OLDER=()
for part in postproc; do
  if "$S/configure" --help | grep -q -- "--disable-$part"; then OLDER+=("--disable-$part"); fi
done
if [ "$ABI" = host ]; then
  FFTARGET=()
else
  FFTARGET=(--target-os=android --arch="$FFARCH" --cpu="$CPU" --enable-cross-compile --cc="$CC" --cxx="$CXX"
    --ar="$AR" --nm="$NM" --ranlib="$RANLIB" --strip="$STRIP" --sysroot="$TC/sysroot" --enable-jni --enable-mediacodec
    "${FFMORE[@]}")
fi
# The decoders a film, a show, a music file or a subtitle can need (old AVI and Windows Media, RealMedia, QuickTime,
# DV and camera formats too), not the hundreds of game, image and lab formats FFmpeg also reads: those would double
# libavcodec. Every name is checked against this FFmpeg's own list, so a typo stops the build.
VIDEO="h264 hevc vp8 vp9 av1 mpeg1video mpeg2video mpeg4 msmpeg4v1 msmpeg4v2 msmpeg4v3 h263 h263i h263p flv
  wmv1 wmv2 wmv3 wmv3image vc1 vc1image theora vp3 vp5 vp6 vp6a vp6f vp7 rv10 rv20 rv30 rv40 svq1 svq3 prores dnxhd
  dvvideo mjpeg mjpegb cinepak indeo3 indeo4 indeo5 huffyuv ffvhuff ffv1 utvideo magicyuv rawvideo v210 qtrle rpza smc
  msrle msvideo1 h264_mediacodec hevc_mediacodec vp8_mediacodec vp9_mediacodec av1_mediacodec mpeg2_mediacodec
  mpeg4_mediacodec"
AUDIO="aac aac_fixed aac_latm ac3 ac3_fixed eac3 truehd mlp dca flac alac opus vorbis mp1 mp1float mp2 mp2float mp3
  mp3float mp3adu mp3adufloat mp3on4 mp3on4float wmav1 wmav2 wmapro wmalossless wmavoice cook ra_144 ra_288 ralf sipr
  atrac3 atrac3p ape wavpack tta tak amrnb amrwb gsm gsm_ms qdm2 qdmc nellymoser speex dsd_lsbf dsd_msbf
  dsd_lsbf_planar dsd_msbf_planar dst mpc7 mpc8 shorten als"
SUBS="ass ssa srt subrip webvtt movtext text dvdsub dvbsub pgssub microdvd mpl2 sami realtext subviewer subviewer1
  vplayer pjs jacosub stl xsub ccaption"
PICTURES="png apng bmp gif webp"
# mpv's own needs from libavfilter (deinterlacing, turning and flipping, sound level) and no more
FILTERS="format aformat null anull bwdif yadif rotate vflip hflip transpose scale
  aresample volume pan setpts asetpts crop pad dynaudnorm loudnorm"
"$S/configure" --list-decoders | tr -s ' \t' '\n' | grep -v '^$' >"$B/ff-decoders.txt"
"$S/configure" --list-filters | tr -s ' \t' '\n' | grep -v '^$' >"$B/ff-filters.txt"
DECODERS="$(grep -E '^(a?dpcm|pcm)_' "$B/ff-decoders.txt" | tr '\n' ' ')"
for d in $VIDEO $AUDIO $SUBS $PICTURES; do
  grep -qx "$d" "$B/ff-decoders.txt" || { echo "FFmpeg has no decoder $d"; exit 1; }
  DECODERS="$DECODERS $d"
done
for f in $FILTERS; do grep -qx "$f" "$B/ff-filters.txt" || { echo "FFmpeg has no filter $f"; exit 1; }; done
[ "$ABI" = host ] && DECODERS="$(echo "$DECODERS" | tr ' ' '\n' | grep -v mediacodec | tr '\n' ' ')"
mkdir -p "$B/ffmpeg"
(
  cd "$B/ffmpeg"
  # every demuxer, parser and protocol; the AC-3 and E-AC-3 encoders (Surround AAC for soundbars) and no other
  # encoder; the spdif muxer only (mpv sends Dolby and DTS to the TV as they are through it); threads and zlib named,
  # since --disable-autodetect would leave them out
  "$S/configure" --prefix="$P" "${FFTARGET[@]}" --pkg-config=pkg-config --pkg-config-flags=--static \
    --extra-cflags="-I$P/include" --extra-ldflags="-L$P/lib -Wl,-z,max-page-size=16384" \
    --enable-pic --enable-shared --disable-static --disable-programs --disable-doc --disable-debug \
    --disable-autodetect --enable-pthreads --enable-zlib --enable-version3 --enable-mbedtls \
    --disable-avdevice --disable-devices --disable-encoders --enable-encoder=ac3,eac3 --disable-muxers --enable-muxer=spdif \
    --disable-decoders --enable-decoder="$(echo $DECODERS | tr ' ' ',')" \
    --disable-filters --enable-filter="$(echo $FILTERS | tr ' ' ',')" \
    --disable-vulkan "${OLDER[@]}" >"$B/ffmpeg-configure.log" 2>&1 \
    || { tail -40 "$B/ffmpeg-configure.log"; tail -80 ffbuild/config.log 2>/dev/null; exit 1; }
  grep -E "^License:" "$B/ffmpeg-configure.log"
  grep -q "^License: LGPL" "$B/ffmpeg-configure.log" || { echo "not an LGPL build"; exit 1; }
  grep -E "^(threading support|network support|External libraries|External libraries providing hardware acceleration):" -A3 "$B/ffmpeg-configure.log" | head -20
)
run ffmpeg-build make -C "$B/ffmpeg" -j"$JOBS"
run ffmpeg-install make -C "$B/ffmpeg" install

# --- mpv (libmpv.so) -----------------------------------------------------------------------------------------------
say "mpv"
if [ "$ABI" = host ]; then
  PLATFORM=(-Dgl=disabled)
else
  PLATFORM=(-Dgl=enabled -Dandroid-media-ndk=enabled -Degl-android=enabled -Daudiotrack=enabled -Dopensles=enabled -Daaudio=enabled
    -Dzlib=enabled)
fi
run mpv-setup meson setup "$B/mpv" "$(src mpv)" "${CROSS[@]}" "${MESON[@]}" --default-library shared \
  --auto-features=disabled -Dlibmpv=true -Dcplayer=false -Dgpl=false -Dbuild-date=false -Dtests=false -Dfuzzers=false \
  -Dmanpage-build=disabled -Dhtml-build=disabled -Dpdf-build=disabled "${PLATFORM[@]}"
sed -n '/Features/,$p' "$B/mpv-setup.log" | head -40 || true
grep -q "define HAVE_GPL 0" "$B/mpv/config.h" || { echo "!! not an LGPL mpv build"; exit 1; }
run mpv-build ninja -C "$B/mpv" install

# --- what goes on --------------------------------------------------------------------------------------------------
say "out"
mkdir -p "$OUT/lib" "$OUT/include"
cp "$P"/lib/libmpv.so "$OUT/lib/"
for l in avcodec avformat avutil avfilter swresample swscale; do cp "$P/lib/lib$l.so" "$OUT/lib/"; done
cp -r "$P/include/mpv" "$P/include/libavcodec" "$P/include/libavutil" "$P/include/libswresample" "$OUT/include/"
"$STRIP" --strip-unneeded "$OUT"/lib/*.so
if [ "$ABI" != host ]; then
  # Android finds a library by its own name only: no version numbers in what each one asks for
  for l in "$OUT"/lib/*.so; do
    echo "$(basename "$l"): $("$TC/bin/llvm-readelf" -d "$l" | grep -E 'NEEDED|SONAME' | sed 's/.*\[\(.*\)\]/\1/' | tr '\n' ' ')"
  done
  if "$TC/bin/llvm-readelf" -d "$OUT"/lib/*.so | grep -E 'NEEDED|SONAME' | grep -qE '\.so\.[0-9]'; then
    echo "!! a library names a versioned file (Android can't load it)"; exit 1
  fi
fi
# which licence each part has, beside the libraries (the APK's licences/ folder has the texts)
{
  for p in $PACKAGES; do echo "$(basename "$(src "$p")")"; done
} >"$OUT/versions.txt"
ls -l "$OUT/lib"
say "done"
