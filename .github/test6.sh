set -x
mkdir -p /tmp/shots
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
sleep 15
adb shell getprop ro.build.version.release > /tmp/shots/android.txt
curl -sSL -o /tmp/b15.apk https://github.com/lekien209/man-xe/releases/download/b15/ManXe.apk
ls -la /tmp/b15.apk >> /tmp/shots/android.txt
adb logcat -c
START=$(date +%s)
timeout 600 adb install /tmp/b15.apk > /tmp/shots/install.txt 2>&1
echo "exit=$? seconds=$(( $(date +%s) - START ))" >> /tmp/shots/install.txt
adb logcat -d -v time > /tmp/shots/logcat_install.txt
adb shell am start -n com.daica.carhud/.MainActivity
sleep 25
adb exec-out screencap -p > /tmp/shots/android6_app.png
adb logcat -d -v time | grep -E "AndroidRuntime|FATAL|carhud|dex2oat|PackageManager" | tail -200 > /tmp/shots/logcat_app.txt
