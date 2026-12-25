export PATH=$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p $ANDROID_AVD_HOME
IMG="system-images;android-34;google_apis;x86_64"; mkdir -p out; P=de.mein.equalizer
yes | sdkmanager "$IMG" emulator platform-tools > /dev/null
echo no | avdmanager create avd -n t -k "$IMG" -d pixel_5
emulator -avd t -no-window -no-snapshot -no-boot-anim ${EMU:--gpu swiftshader_indirect} > out/emu.txt 2>&1 &
for i in $(seq 1 80); do [ "$(timeout 10 adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ] && break; sleep 3; done; echo "boot $i"; tail -3 out/emu.txt; [ $i -lt 80 ] || exit 1; sleep 15
alive(){ timeout 10 adb shell true 2>/dev/null || { echo "EMULATOR WEG vor $1"; tail -5 out/emu.txt; exit 1; }; }
shot(){ alive $1; adb exec-out screencap -p > out/$1.png; }
tap(){ # Text der Schaltflaeche
  adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb exec-out cat /sdcard/u.xml > out/u-$RANDOM.xml; adb exec-out cat /sdcard/u.xml > u.xml
  xy=$(python3 - "$1" <<'P'
import re,sys
for n in re.findall(r'<node [^>]*>',open('u.xml').read()):
    if sys.argv[1] in (re.search(r' text="([^"]*)"',n)[1],re.search(r'content-desc="([^"]*)"',n)[1]):
        a,b,c,d=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups());print((a+c)//2,(b+d)//2);break
P
); echo "tap $1: $xy"; [ -z "$xy" ] && python3 -c "import re;print([x for p in re.findall(r' text=.([^\x22]*).[^>]*?content-desc=.([^\x22]*).',open('u.xml').read()) for x in p if x][:60])"; [ -n "$xy" ] && adb shell input tap $xy; sleep 3; }
adb install app/build/outputs/apk/release/app-release.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c; adb logcat > out/live.txt 2>&1 &
adb shell am start -W -n $P/.MainActivity; sleep 8; shot 1-start
adb shell dumpsys media.audio_flinger > out/flinger-start.txt
tap "Bass Boost"; [ -z "$xy" ] && tap "Bass Boost"
adb shell input swipe 500 1800 500 500; sleep 2; shot 2-unten
tap "Schutz vor Verzerrung"; shot 3-schutz
adb shell am start -W -n $P/.TestActivity; sleep 2; shot 4-widget
tap "Nächstes Preset"; adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell am start -n $P/.TestActivity; sleep 2; shot 5-widget-weiter
tap "An"; adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell am start -n $P/.TestActivity; sleep 2; shot 6-widget-aus
adb shell dumpsys media.audio_flinger > out/flinger-aus.txt
tap "Aus"; adb shell input keyevent KEYCODE_HOME; sleep 2; shot 7-startbildschirm
adb shell cmd statusbar expand-notifications; sleep 3; shot 8-meldung; adb shell cmd statusbar collapse; sleep 1
adb shell input swipe 500 1900 500 400; sleep 3; shot 9-apps
adb shell dumpsys activity services $P > out/service.txt
adb logcat -d > out/log.txt; for f in start aus; do echo "== $f"; grep -A3 'effects for session' out/flinger-$f.txt; grep -E 'name: Dyn|^\s+000' out/flinger-$f.txt | head -5; done
echo "== fehler"; grep -E 'FATAL|E AndroidRuntime|W Equalizer|Uncaught' out/log.txt | head -20 | tee out/fehler.txt
kill %2; rm -f out/live.txt; adb emu kill; exit 0
