set -u
PKG=io.github.sgs2ofameer.ps4companion
APK=$(ls PS4DMCompanion-v*.apk | head -1)
mkdir -p shots /tmp/h
curl -sL -o /tmp/old.apk https://github.com/sgs2ofameer/PS4DM-Companion-App/releases/download/v1.0/PS4DMCompanion-v1.0.apk
sudo ip addr add 10.0.2.2/32 dev lo
cat > /tmp/fake.py <<'PY'
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json, time
seen = set()
class H(BaseHTTPRequestHandler):
    def out(s, code, body, ct='application/json', extra={}):
        s.send_response(code); s.send_header('Content-Type', ct)
        h = dict(extra); s.send_header('Content-Length', h.pop('len', len(body)))
        for k, v in h.items(): s.send_header(k, v)
        s.end_headers(); s.wfile.write(body)
    def do_HEAD(s): s.do_GET(True)
    def do_GET(s, head=False):
        print(s.command, s.path, dict(s.headers), flush=True)
        if s.path.startswith('/f/'):
            name = s.path[3:]
            if s.path not in seen:      # the app's browser asks first: give it a file to capture
                seen.add(s.path)
                return s.out(200, b'x' * 1000, 'application/zip', {'Content-Disposition': 'attachment; filename=' + name})
            if name.startswith('Huge'):
                return s.out(206, b'x', 'application/octet-stream', {'Content-Range': 'bytes 0-0/900000000000000', 'Accept-Ranges': 'bytes'})
            time.sleep(8)               # PS4DM asks next: fail a while later
            return s.out(404, b'no', 'text/plain')
        s.out(200, json.dumps({"success": True, "data": []}).encode())
    def do_POST(s):
        s.rfile.read(int(s.headers['Content-Length']))
        time.sleep(35)
        s.out(400, json.dumps({"success": False, "error": "UNSUPPORTED_SITE", "detail": "This site is not supported."}).encode())
ThreadingHTTPServer(('0.0.0.0', 8765), H).serve_forever()
PY
python3 -I /tmp/fake.py > shots/fake.log 2>&1 &
PS4DM_TEST_PIN=4321 PS4DM_TORBOX=http://127.0.0.1:8765 PS4DM_HOME=/tmp/h ./psdm/build/host/ps4dm_host > shots/ps4dm.log 2>&1 &
trap 'pkill -f ps4dm_host; pkill -f fake.py' EXIT
sleep 60
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global hide_error_dialogs 1; adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null; sleep 20
adb logcat -G 16M; adb logcat -c
fail=0
ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml | tr '>' '\n'; }
bounds() { ui | grep -E "$1" | head -1 | sed -nE 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p'; }
center() { local XY n=0; while [ $n -lt 5 ]; do XY=$(bounds "$1"); [ -n "$XY" ] && break; n=$((n+1)); sleep 3; done; [ -n "$XY" ] || return 1; set -- $XY; echo "$(( ($1+$3)/2 )) $(( ($2+$4)/2 ))"; }
tap() { local p; p=$(center "$1") || { echo "NOTFOUND $1" >> shots/result.txt; shot "missing-$RANDOM"; fail=1; return 1; }; adb shell input tap $p; sleep 3; }
id() { echo "resource-id=\"$PKG:id/$1\""; }
back() { adb shell input keyevent KEYCODE_BACK; sleep 3; }
home() { adb shell input keyevent KEYCODE_HOME; sleep 2; }
shot() { sleep 1; adb exec-out screencap -p > "shots/$1.png"; }
check() { if [ "$2" = "$3" ]; then echo "OK $1 ($2)" | tee -a shots/result.txt; else echo "FAIL $1: got $2 want $3" | tee -a shots/result.txt; fail=1; fi; }
has() { ui | grep -qE "$1" && echo yes || echo no; }
waitfor() { local n=0; while [ $n -lt ${2:-10} ]; do ui | grep -qE "$1" && { echo yes; return; }; n=$((n+1)); sleep 3; done; echo no; }
open() { adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep ${1:-6}; }
reopen() { adb shell am force-stop $PKG; open ${1:-8}; }
capture() { adb shell am start -W -a android.intent.action.VIEW -d "http://10.0.2.2:8765/f/$1" -n $PKG/.MainActivity >/dev/null; sleep 6; }
notes() { adb shell dumpsys notification --noredact | grep -E "android\.(title|text|bigText)=" ; }
noted() { local n=0; while [ $n -lt ${2:-15} ]; do notes | grep -qE "$1" && { echo yes; return; }; n=$((n+1)); sleep 3; done; echo no; }
shade() { adb shell cmd statusbar expand-notifications; sleep 3; shot "$1"; adb shell cmd statusbar collapse; sleep 2; }

# ---- link the released 1.0, then update over it
adb install -r /tmp/old.apk || exit 1
open 25
tap 'text="10.0.2.2"'
tap 'class="android.widget.EditText".*text=""|text="".*class="android.widget.EditText"'
adb shell input text 4321; sleep 2; back
tap 'text="Save"'; sleep 6
if [ "$(has 'text="/tmp/h"')" = yes ]; then tap 'text="/tmp/h"'; tap 'text="Save"'; fi
adb install -r "$APK" || { echo "FAIL update-over-1.0" >> shots/result.txt; exit 1; }
echo "OK update-over-1.0" >> shots/result.txt
reopen 10
check link-kept "$(has 'text="PS4 connection"')" no
shot en-00-whatsnew; if [ "$(has 'What')" = yes ]; then back; fi

# ---- A: a file too big, with the app on screen: a window with the fix
capture Huge-Game.rar
tap "$(id fabLinks)"; sleep 2
tap "$(id btnSend)"; sleep 4
shot en-01-options
tap 'text="Send to PS4"'; sleep 2
if [ "$(has 'permission_allow_button')" = yes ]; then tap 'permission_allow_button"'; fi
check window-space "$(waitfor 'Change folder' 15)" yes
shot en-02-window-space
tap 'text="Close"'; back

# ---- B: a link that fails later, app in the background: a notification
capture Missing-Game.zip
tap "$(id fabLinks)"; sleep 2
tap "$(id btnSend)"; sleep 4
tap 'text="Send to PS4"'; home
check notif-404 "$(noted 'HTTP 404')" yes
shade en-03-notification
notes > shots/notes-en.txt

# ---- downloads screen
reopen
tap "$(id btnMenu)"; tap 'text="PS4 downloads"'; sleep 6
shot en-04-downloads
check folder-line "$(has 'Saving to: ')" yes
check change-folder-button "$(has 'text="Change folder"')" yes
back

# ---- C: TorBox refuses, started from PS4DM's page, followed once the downloads screen is seen
curl -s --noproxy '*' -u :4321 -d '{"key":"12345678-1234-1234-1234-123456789abc"}' http://127.0.0.1:8130/api/torbox/key > shots/tbkey.txt
curl -s --noproxy '*' -u :4321 -d '{"link":"http://10.0.2.2:8765/f/Other.zip","dir":"/tmp/h"}' http://127.0.0.1:8130/api/torbox > shots/tbadd.txt

# ---- the same in Arabic
adb shell cmd locale set-app-locales $PKG --locales ar; sleep 6
reopen 10
curl -s --noproxy '*' -u :4321 -d '{"link":"http://10.0.2.2:8765/f/Third.zip","dir":"/tmp/h"}' http://127.0.0.1:8130/api/torbox >> shots/tbadd.txt
tap "$(id btnMenu)"; tap 'text="تحميلات PS4"'; sleep 3; home
check notif-torbox-ar "$(noted 'TorBox')" yes
shade ar-01-notification
notes > shots/notes-ar.txt
reopen 8
tap "$(id btnMenu)"; tap 'text="تحميلات PS4"'; sleep 8
shot ar-02-downloads
back
capture Huge-Arabic.rar
tap "$(id fabLinks)"; sleep 2
tap "$(id btnSend)"; sleep 4
shot ar-03-options
tap 'text="إرسال إلى PS4"'
check window-ar "$(waitfor 'تغيير المجلد' 15)" yes
shot ar-04-window
ids() { curl -s --noproxy '*' -u :4321 http://127.0.0.1:8130/api/state | python3 -I -c 'import json,sys; print(" ".join(str(d["id"]) for d in json.load(sys.stdin)["downloads"] if "Arabic" in d["url"]))'; }
before=$(ids)
tap 'text="تغيير المجلد"'; sleep 4; shot ar-05-resend
tap 'text="إرسال إلى PS4"'; sleep 10
after=$(ids)
echo "resend: before=[$before] after=[$after]" >> shots/result.txt
check resend-replaces-old "$([ -n "$before" ] && [ "$(echo $after | wc -w)" = 1 ] && [ "$after" != "$before" ] && echo yes || echo no)" yes
shot ar-06-after-resend; back; back

# ---- Portuguese screens
adb shell cmd locale set-app-locales $PKG --locales pt-BR; sleep 6
reopen 10
tap "$(id btnMenu)"; tap 'text="Downloads do PS4"'; sleep 8; shot pt-01-downloads

sleep 75
adb shell dumpsys activity services $PKG > shots/services.txt
check service-stops "$(grep -q 'ServiceRecord.*Ps4WatchService' shots/services.txt && echo running || echo stopped)" stopped

curl -s --noproxy '*' -u :4321 http://127.0.0.1:8130/api/state > shots/state.json
adb logcat -d > shots/logcat.txt
if grep -A20 "FATAL EXCEPTION" shots/logcat.txt | grep -q $PKG; then echo "FAIL crash" >> shots/result.txt; fail=1; fi
cat shots/result.txt
exit $fail
