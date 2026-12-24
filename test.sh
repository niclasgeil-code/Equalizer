export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p $ANDROID_AVD_HOME
IMG="system-images;android-34;google_apis;x86_64"; mkdir -p out; P=de.mein.equalizer
yes | sdkmanager "$IMG" emulator platform-tools > /dev/null
echo no | avdmanager create avd -n t -k "$IMG" -d pixel_5
emulator -avd t -no-window -no-snapshot -no-boot-anim -gpu swiftshader_indirect > out/emu.txt 2>&1 &
for i in $(seq 1 80); do [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ] && break; sleep 3; done; echo "boot $i"; tail -3 out/emu.txt; [ $i -lt 80 ] || exit 1; sleep 15
shot(){ adb exec-out screencap -p > out/$1.png; }
tap(){ # Text der Schaltflaeche
  adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb exec-out cat /sdcard/u.xml > out/u-$RANDOM.xml; adb exec-out cat /sdcard/u.xml > u.xml
  xy=$(python3 - "$1" <<'P'
import re,sys
for n in re.findall(r'<node [^>]*>',open('u.xml').read()):
    if sys.argv[1] in (re.search(r' text="([^"]*)"',n)[1],re.search(r'content-desc="([^"]*)"',n)[1]):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups());print((a+c)//2,(b+d)//2);break
P
); echo "tap $1: $xy"; [ -z "$xy" ] && python3 -c "import re;print([x for p in re.findall(r' text=.([^\x22]*).[^>]*?content-desc=.([^\x22]*).',open('u.xml').read()) for x in p if x][:60])"; [ -n "$xy" ] && adb shell input tap $xy; sleep 3; }
python3 - <<'P'
import wave,struct,math
w=wave.open('Testton.wav','w');w.setnchannels(2);w.setsampwidth(2);w.setframerate(44100)
w.writeframes(b''.join(struct.pack('<hh',*[int(8000*math.sin(i*.03))]*2) for i in range(44100*60)));w.close()
P
adb push Testton.wav /sdcard/Download/ ; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/Testton.wav > /dev/null
adb install app/build/outputs/apk/release/app-release.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c; adb shell am start -W -n $P/.MainActivity; sleep 8; shot 1-start
tap "Bass Boost"; [ -z "$xy" ] && tap "Bass Boost"; shot 2-preset
adb shell input swipe 500 1500 500 700; sleep 2; tap "Alle Apps"; shot 3-alle
adb shell dumpsys media.audio_flinger > out/flinger-alle.txt; adb shell dumpsys activity services $P > out/service-alle.txt
tap "Erkannte Apps"; adb shell am broadcast -a android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION --ei android.media.extra.AUDIO_SESSION 4242 --es android.media.extra.PACKAGE_NAME com.android.chrome; sleep 2; shot 4-erkannt
tap "Nur hier"; adb shell input swipe 500 1500 500 300; sleep 2; tap "Songs laden"; sleep 3; shot 5-auswahl
tap "Testton.wav"; if [ -z "$xy" ]; then tap "Show roots"; tap "Downloads"; tap "Testton.wav"; fi; sleep 4; shot 6-laeuft
adb shell dumpsys media_session > out/session.txt; adb shell dumpsys media.audio_flinger > out/flinger-player.txt
adb shell input keyevent KEYCODE_HOME; sleep 5; adb shell cmd statusbar expand-notifications; sleep 3; shot 7-meldung
adb shell dumpsys media_session > out/session-hintergrund.txt; adb shell dumpsys activity services $P > out/service-player.txt
adb logcat -d > out/log.txt
grep -E 'FATAL|AndroidRuntime|Equalizer|chromium.*(ERR|Uncaught)' out/log.txt | head -40 | tee out/fehler.txt
for f in alle player; do echo "== $f"; grep -E 'Effect Chains|effects for session|Session ID|Name:|name:|DynamicsProc|Dynamics' out/flinger-$f.txt | sort | uniq -c | head -20; done
echo "== dienst"; grep -E 'isForeground|foregroundId' out/service-*.txt
echo "== sitzung"; grep -A25 MeinEqualizer out/session-hintergrund.txt | grep -E 'active=|state=|metadata' | head
adb emu kill; exit 0
