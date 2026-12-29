"""Installs the app on a connected (emulated) phone, uses it like a person would and checks what happens.

Usage: python3 tools/phone_test.py <apk> <folder from test_music.py>
Pictures and results go to the folder "screens".
"""
import os
import re
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET

from report import note

PKG = "de.tfrog.offlinemusic"
OUT = "screens"
results = []
W, H = 1080, 2400


# ---- talking to the phone

def adb(*a, timeout=120, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return r.stdout if raw else (r.stdout + r.stderr).decode("utf-8", "replace")


def sh(cmd, timeout=120):
    return adb("shell", cmd, timeout=timeout)


def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", raw=True))


def screen(tries=5):
    """Everything on the screen as (text, description, box)."""
    out = ""
    for _ in range(tries):
        out = sh("uiautomator dump /sdcard/ui.xml", timeout=60)
        if "dumped" in out:
            try:
                root = ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml", raw=True).decode("utf-8", "replace"))
            except ET.ParseError:
                continue
            found = []
            for n in root.iter("node"):
                box = tuple(map(int, re.findall(r"-?\d+", n.get("bounds", "[0,0][0,0]"))))
                found.append((n.get("text", ""), n.get("content-desc", ""), box))
            return found
        time.sleep(1)
    raise AssertionError(f"can't read the screen: {out.strip()[:200]}")


def find(what, seconds=12):
    """Waits for a text or description. A * at the end stands for anything."""
    end = time.time() + seconds
    while True:
        seen = screen()
        for text, says, box in seen:
            for s in (text, says):
                if s and (s == what or (what.endswith("*") and s.startswith(what[:-1]))):
                    return s, box
        if time.time() > end:
            raise AssertionError(f"“{what}” isn't there, only: {[t or d for t, d, _ in seen if t or d][:40]}")
        time.sleep(.7)


def there(what):
    try:
        find(what, 0)
        return True
    except AssertionError:
        return False


def texts():
    return [t for t, _, _ in screen() if t]


def tap(what, seconds=12):
    s, (x1, y1, x2, y2) = find(what, seconds)
    sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
    time.sleep(1)
    return s


def swipe(x1, y1, x2, y2, ms=250):
    sh(f"input swipe {int(x1)} {int(y1)} {int(x2)} {int(y2)} {ms}")
    time.sleep(1.2)


def back():
    sh("input keyevent 4")
    time.sleep(1)


def session():
    """state (3 = playing, 2 = paused), place in ms, song, length of the queue"""
    t = sh("dumpsys media_session")
    i = t.find(f"package={PKG}")
    assert i >= 0, "the player isn't known to Android"
    t = t[i:i + 5000]
    state = int(re.search(r"state=(?:[A-Z_]+\()?(\d+)", t).group(1))
    place = int(re.search(r"position=(-?\d+)", t).group(1))
    updated = int(re.search(r"updated=(\d+)", t).group(1))
    if state == 3:
        place += int(float(sh("cat /proc/uptime").split()[0]) * 1000) - updated
    song = re.search(r"description=(.*)", t)
    queue = re.search(r"queueTitle=.*?size=(\d+)", t)
    return state, place, song.group(1).strip() if song else "", int(queue.group(1)) if queue else 0


def media(key):
    sh(f"cmd media_session dispatch {key}")
    time.sleep(1.2)


def wait_song(name, seconds=15):
    end = time.time() + seconds
    while name not in session()[2]:
        assert time.time() < end, f"“{name}” should play, but it's “{session()[2]}”"
        time.sleep(.6)


def must(ok, why):
    assert ok, why


def step(name):
    def run(f):
        t = time.time()
        try:
            extra = f()
            results.append(f"ok      {name}{f' ({extra})' if extra else ''}")
        except Exception as e:
            results.append(f"FAILED  {name}: {e}" + ("" if isinstance(e, AssertionError) else "\n" + traceback.format_exc()[-700:]))
            shot(f"failed-{len(results):02d}")
        print(f"{results[-1]}  [{time.time() - t:.0f} s]", flush=True)
    return run


def tidy():
    """Clock, battery and network as in a brochure."""
    for c in ("enter", "clock -e hhmm 0941", "notifications -e visible false", "battery -e level 100 -e plugged false", "network -e wifi show -e level 4 -e fully true", "network -e mobile hide"):
        sh(f"am broadcast -a com.android.systemui.demo -e command {c}")


# ---- the test

apk, music = sys.argv[1], sys.argv[2]
os.makedirs(OUT, exist_ok=True)
extra = os.path.join("/tmp", "New from a friend.mp3")
subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", os.path.join(music, "Kite.mp3"), "-c", "copy", "-metadata", "title=Postcard", "-metadata", "artist=Low Tide Club", extra], check=True)

sh("settings put global hide_error_dialogs 1; settings put secure immersive_mode_confirmations confirmed; cmd uimode night yes; settings put system screen_off_timeout 600000")
sh("cmd overlay enable com.android.internal.systemui.navbar.gestural")
sh("settings put global sysui_demo_allowed 1")
size = re.search(r"(\d+)x(\d+)", sh("wm size"))
W, H = int(size.group(1)), int(size.group(2))
dp = int(re.search(r"(\d+)", sh("wm density")).group(1)) / 160
print(f"screen {W}x{H}, {dp} px per dp")

# The storage of a freshly started phone isn't always ready, so this is repeated until all files are known to Android.
for attempt in range(12):
    sh("mkdir -p /sdcard/Music/Test /sdcard/Ringtones")
    print(adb("push", music + "/.", "/sdcard/Music/Test/", timeout=300).strip()[-200:])
    adb("push", extra, "/sdcard/Ringtones/")
    sh("content call --uri content://media --method scan_volume --arg external_primary", timeout=200)
    time.sleep(4)
    known = sh("content query --uri content://media/external/audio/media --projection _id:title:artist:album:duration:is_music")
    if known.count("Row:") >= 15 and "Postcard" in known:
        break
    print(f"only {known.count('Row:')} files known: {known[:300]}")
    time.sleep(8)
print(known[:3000])
print(adb("install", "-r", apk, timeout=300).strip())
adb("logcat", "-c")


@step("asks for access, then lists the songs without the very short one")
def _():
    sh(f"am start -W -n {PKG}/.MainActivity")
    find("Allow access", 30)
    shot("01-welcome")
    tidy()
    tap("Allow access")
    tap("Allow")
    find("Shuffle 13 songs", 30)
    time.sleep(3)
    shot("02-songs")
    seen = texts()
    must("Door Slam" not in seen, "the 4 s file should be hidden")


@step("sorts by title")
def _():
    tap("Newest")
    shot("03-sort")
    tap("Title")
    time.sleep(1)
    seen = [t for t in texts() if t in ("Echo", "Kite", "Overcast", "Paper Lanterns", "Sommerregen")]
    must(seen == ["Echo", "Kite", "Overcast", "Paper Lanterns", "Sommerregen"], f"order is {seen}")


@step("plays a song when it's tapped")
def _():
    tap("Paper Lanterns")
    time.sleep(4)
    state, place, song, queue = session()
    must(state == 3 and "Paper Lanterns" in song, f"state {state}, {song}")
    must(1500 < place < 15000, f"place {place}")
    must(queue == 13, f"{queue} songs in the queue")
    shot("04-playing")
    return f"{place} ms after 4 s"


@step("the strip pulls up to the player, the waveform is read")
def _():
    swipe(W * .4, H - 60 * dp, W * .4, H * .25, 220)
    time.sleep(3)
    shot("05-player")
    for _ in range(20):
        waves = re.findall(r"(\d+ s read in \d+ ms)", adb("logcat", "-d", "-s", "Waves"))
        if waves:
            break
        time.sleep(1)
    must(waves, "no waveform in the log")
    return ", ".join(waves)


@step("pause, next and previous from outside the app")
def _():
    media("pause")
    must(session()[0] == 2, "should be paused")
    find("Next: *")
    media("next")
    wait_song("recording_07")
    find("recording_07")
    shot("06-no-cover")
    media("previous")
    wait_song("Paper Lanterns")


@step("swiping the cover changes the song and it stays paused")
def _():
    swipe(W * .85, H * .3, W * .1, H * .3, 180)
    wait_song("recording_07")
    must(session()[0] == 2, "should still be paused")
    swipe(W * .15, H * .3, W * .9, H * .3, 180)
    wait_song("Paper Lanterns")


@step("the heart makes a favorite")
def _():
    tap("Add to favorites")
    find("Remove from favorites")


def seek(part):
    _, (x1, y1, x2, y2) = find("Place in the song")
    sh(f"input tap {int(x1 + (x2 - x1) * part)} {(y1 + y2) // 2}")
    time.sleep(1.2)


@step("a tap on the waveform goes to that place")
def _():
    seek(.75)
    place = session()[1]
    must(abs(place / 151_000 - .75) < .02, f"place {place} of 151000")
    shot("07-seek")
    return f"{place / 1510:.1f} % instead of 75 %"


@step("the next song starts on its own")
def _():
    seek(.985)
    media("play")
    wait_song("recording_07", 12)
    must(session()[0] == 3, "should go on playing")
    media("pause")


@step("shuffle mixes the queue and goes back to the old order")
def _():
    first = find("Next: *")[0]
    must(first == "Next: Rooftop Season (Extended Night Version)", first)
    orders = set()
    for _ in range(3):
        tap("Shuffle")
        orders.add(find("Next: *")[0])
        must(session()[3] == 13, "songs got lost")
        must("recording_07" in session()[2], "the playing song changed")
        tap("Shuffle")
        must(find("Next: *")[0] == first, "the old order isn't back")
    must(len(orders) > 1, f"always the same: {orders}")
    return ", ".join(o[6:] for o in orders)


@step("the queue shows, sorts and removes songs")
def _():
    tap("Next: *")
    time.sleep(1)
    shot("08-queue")
    _, a = find("Move Rooftop Season*")
    _, b = find("Move Static Bloom")
    x = (a[0] + a[2]) // 2
    swipe(x, (a[1] + a[3]) // 2, x, (b[1] + b[3]) // 2 + 6 * dp, 1800)
    time.sleep(1)
    shot("09-queue-moved")
    names = [t for t in texts() if t in ("Sommerregen", "Static Bloom", "Rooftop Season (Extended Night Version)")]
    must(names == ["Sommerregen", "Static Bloom", "Rooftop Season (Extended Night Version)"], f"order is {names}")
    tap("Remove Sommerregen")
    must(session()[3] == 12, f"{session()[3]} songs in the queue")
    tap("Show cover")
    must(find("Next: *")[0] == "Next: Static Bloom", find("Next: *")[0])


@step("sleep timer: stops after this song")
def _():
    tap("Sleep timer")
    shot("10-sleep")
    tap("After this song")
    find("Stops after this song")
    seek(.98)
    media("play")
    time.sleep(7)
    state, place, song, _ = session()
    must(state != 3, f"still playing {song} at {place}")
    must(not there("Stops after this song"), "the timer should be off again")


@step("sleep timer: minutes")
def _():
    tap("Sleep timer")
    tap("30 min")
    find("Stops in 30 min")
    tap("Sleep timer")
    tap("Turn off the timer")
    must(not there("Stops in*"), "the timer should be off")


@step("back closes the player, playlists can be made")
def _():
    back()
    tap("Playlists")
    find("Favorites")
    tap("New playlist")
    time.sleep(1)
    sh("input text 'Night%sdrive'")
    time.sleep(1)
    shot("11-new-playlist")
    tap("Create")
    find("Add to “Night drive”")
    for s in ("Echo", "Kite", "Overcast", "Paper Lanterns"):
        tap(s)
    shot("12-pick")
    tap("Done")
    find("4 songs, 9 min")
    time.sleep(1)
    shot("13-playlist")


@step("a playlist can be sorted by hand")
def _():
    tap("More")
    tap("Change order")
    _, a = find("Move Echo")
    _, b = find("Move Overcast")
    x = (a[0] + a[2]) // 2
    swipe(x, (a[1] + a[3]) // 2, x, (b[1] + b[3]) // 2 + 6 * dp, 1800)
    shot("14-order")
    tap("Done")
    names = [t for t in texts() if t in ("Echo", "Kite", "Overcast")]
    must(names == ["Kite", "Overcast", "Echo"], f"order is {names}")
    tap("Play")
    wait_song("Kite")
    must(session()[3] == 4, f"{session()[3]} songs in the queue")
    media("pause")
    back()
    time.sleep(1)
    shot("15-playlists")


@step("albums and artists")
def _():
    tap("Albums")
    time.sleep(1)
    shot("16-albums")
    tap("Slow Harbor")
    find("3 songs, 8 min")
    time.sleep(1)
    shot("17-album")
    names = [t for t in texts() if t in ("Paper Lanterns", "Harbor Lights, Long After Closing Time", "Tide Table")]
    must(names == ["Paper Lanterns", "Harbor Lights, Long After Closing Time", "Tide Table"], f"order is {names}")
    back()
    tap("Artists")
    time.sleep(1)
    shot("18-artists")
    tap("Vanta Kid")
    find("2 songs, 5 min")
    back()
    find("Linden & Rauch")


@step("search")
def _():
    tap("Search")
    time.sleep(1.5)
    sh("input text 'har'")
    time.sleep(1.5)
    shot("19-search")
    seen = texts()
    must("Harbor Lights, Long After Closing Time" in seen and "Haru Tsukumo" in seen and "Slow Harbor" in seen, f"found {seen}")
    must("Echo" not in seen, "Echo doesn't match")
    while there("Clear"):
        back()


@step("shuffle everything")
def _():
    tap("Songs")
    tap("Shuffle 13 songs")
    time.sleep(2)
    state, _, song, queue = session()
    must(state == 3 and queue == 13, f"state {state}, {queue} songs")
    media("next")
    media("next")
    must(session()[2] != song, "still the same song")
    media("pause")
    tap("More about Echo")
    tap("Play next")
    must(session()[3] == 14, f"{session()[3]} songs in the queue")
    tap("Playlists")
    tap("Night drive")
    tap("Play")
    wait_song("Kite")
    media("pause")
    back()


@step("song menu")
def _():
    tap("Songs")
    tap("More about Kite")
    time.sleep(1)
    shot("20-menu")
    tap("Play next")
    must(session()[3] == 5, f"{session()[3]} songs in the queue")


@step("plays on with the screen off")
def _():
    media("play")
    sh("input keyevent 3")
    time.sleep(1)
    sh("input keyevent 223")
    time.sleep(3)
    a = session()
    time.sleep(12)
    b = session()
    sh("input keyevent 224")
    must(a[0] == 3 and b[0] == 3, f"states {a[0]}, {b[0]}")
    must(a[2] != b[2] or 9000 < b[1] - a[1] < 16000, f"place went from {a[1]} to {b[1]}")
    time.sleep(1)
    shot("21-lockscreen")
    sh("wm dismiss-keyguard")
    time.sleep(1)
    tidy()
    sh("cmd statusbar expand-notifications")
    time.sleep(2)
    shot("22-notification")
    sh("cmd statusbar collapse")
    return f"{b[1] - a[1]} ms in 12 s"


@step("remembers the queue and the place after the app was closed for good")
def _():
    media("pause")
    time.sleep(2)
    before = session()
    sh(f"am force-stop {PKG}")
    time.sleep(1)
    sh(f"am start -W -n {PKG}/.MainActivity")
    time.sleep(5)
    find("Play")
    shot("23-restart")
    media("play")
    time.sleep(2)
    after = session()
    must(after[2] == before[2] and after[3] == before[3], f"{before} became {after}")
    must(0 <= after[1] - before[1] < 7000, f"place {before[1]} became {after[1]}")
    media("pause")


@step("shared files are copied into the library, but only once")
def _():
    ids = re.search(r"_id=(\d+), title=Postcard", sh("content query --uri content://media/external/audio/media --projection _id:title")).group(1)
    send = f"am start -n {PKG}/.MainActivity -a android.intent.action.SEND -t audio/mpeg --grant-read-uri-permission --eu android.intent.extra.STREAM content://media/external/audio/media/{ids}"
    sh(send)
    find("Added 1 song", 8)
    find("Shuffle 14 songs", 15)
    sh(send)
    find("1 was already here", 8)
    must("Offline Music" in sh("ls /sdcard/Music"), "folder is missing")
    tap("Title")
    tap("Newest first")
    time.sleep(1.5)
    must(texts().index("Postcard") < texts().index("Low Tide Club") and there("Postcard"), "the new song should be at the top")
    shot("24-added")


@step("a song can be deleted")
def _():
    tap("More about Postcard")
    tap("Delete from phone")
    time.sleep(1.5)
    shot("25-delete")
    tap("Allow", 8)
    find("Shuffle 13 songs", 15)
    must("Postcard" not in texts(), "still in the list")


@step("settings")
def _():
    tap("Settings")
    find("From the cover")
    shot("26-settings")
    swipe(W / 2, H * .75, W / 2, H * .2, 300)
    shot("27-settings-2")
    swipe(W / 2, H * .2, W / 2, H * .8, 300)
    tap("Light")
    time.sleep(1)
    shot("28-settings-light")
    back()
    time.sleep(1)
    tap("Static Bloom")
    time.sleep(3)
    shot("29-light")
    swipe(W * .4, H - 60 * dp, W * .4, H * .25, 220)
    time.sleep(3)
    shot("30-light-player")
    media("pause")


@step("on its side")
def _():
    sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
    time.sleep(3)
    tidy()
    shot("31-landscape-player")
    find("Next: *")
    tap("Close the player")
    time.sleep(1)
    shot("32-landscape-songs")
    swipe(H * .4, W - 56 * dp, H * .4, W * .2, 250)
    time.sleep(1)
    find("Next: *")
    tap("Close the player")


@step("large letters")
def _():
    sh("settings put system user_rotation 0")
    time.sleep(3)
    sh("settings put system font_scale 1.3")
    time.sleep(3)
    shot("33-large-songs")
    swipe(W * .4, H - 60 * dp, W * .4, H * .25, 220)
    time.sleep(2)
    shot("34-large-player")
    sh("settings put system font_scale 1.0")
    time.sleep(1)


@step("never crashed")
def _():
    log = adb("logcat", "-d", "-v", "brief")
    bad = re.findall(r".*(?:FATAL EXCEPTION|ANR in de\.tfrog).*", log)
    with open(f"{OUT}/log.txt", "w") as f:
        f.write("\n".join(x for x in log.splitlines() if re.match(r"(E/AndroidRuntime|./(Waves|PlaybackService|Library|Store|ExoPlayer\w*|MediaSession\w*)\s*\()", x))[-60000:])
    must(not bad, "\n".join(bad + re.findall(r"E/AndroidRuntime.*", log)[:25]))


failed = [r for r in results if r.startswith("FAILED")]
with open(f"{OUT}/results.txt", "w") as f:
    f.write("\n".join(results))
note("error" if failed else "notice", f"Phone test, {len(results) - len(failed)} of {len(results)} ok", "\n".join(results))
sys.exit(1 if failed else 0)
