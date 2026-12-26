set -x
adb shell wm size 1224x924; adb shell wm density 210; sleep 3
adb install -r -t $(find src/android/app/build/outputs/apk/vanilla -name "*debug*.apk" | head -1)
adb install -r -t $(find src/android/app/build/outputs/apk/androidTest -name "*.apk" | head -1)
P=io.github.jvisawesome.frosty3d.debug
adb logcat -c
mkdir -p live
adb shell am instrument -w $P.test/org.citra.citra_emu.LiveRunner | tee live/result.txt
adb logcat -d | grep -E "Citra|Frosty|citra|AndroidRuntime|DEBUG   |EGL|libEGL" | tail -300 > live/log.txt
adb pull /sdcard/Android/data/$P/files/live live/ || true
ls -R live
