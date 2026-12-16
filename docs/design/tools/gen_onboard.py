"""Generates docs/design/src/pages/onboard.html. Edit this file and rerun: python3 tools/gen_onboard.py"""
import os; ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")  # run: python3 tools/gen_onboard.py
OUT = os.path.join(ROOT, "src", "pages", "onboard.html")

# Scenario: 19:43. The user was at Jernbanetorget, boarded metro 2 towards Ellingsrudåsen at 19:41 and is now
# in the tunnel towards Grønland. Saved destinations as on the on-spot page: Lillestrøm stasjon and Majorstuen.

MODE_IC = dict(bus="directions_bus", tram="tram", metro="subway", train="train", express="train", ferry="directions_boat")
MODE_NAME = dict(bus="Bus", tram="Tram", metro="Metro", train="Train", express="Airport express train", ferry="Ferry")

UID = [0]
def uid(p):
    UID[0] += 1
    return f"{p}{UID[0]}"


def pill(line, mode, sm=False):
    return f'<span class="pill{" sm" if sm else ""} line-{mode}" aria-label="{MODE_NAME[mode]} {line}">{line}</span>'


def header():
    hours = [("20", "rainy", "8°"), ("21", "rainy", "8°"), ("22", "cloud", "7°"), ("23", "partly_cloudy_night", "6°")]
    hrs = "".join(f'<li><span class="h">{h}</span><i data-icon="{ic}"></i><span class="tmp">{tp}</span></li>' for h, ic, tp in hours)
    return ('<header class="b-head"><div class="b-clock"><span class="clock">19:43</span><span class="date"><b>Fri</b> 2 Oct</span></div>'
            '<div class="b-actions"><button class="icon-btn" aria-label="Find a route" data-goto="sheets/search/empty"><i data-icon="search"></i></button>'
            '<button class="icon-btn" aria-label="Settings" data-goto="settings/main/onspot"><i data-icon="settings"></i></button></div>'
            '<div class="b-wx"><div class="b-now"><i data-icon="rainy" class="wx"></i><span class="tmp">8°</span><span class="wx-label">Light rain</span></div>'
            f'<ol class="b-hours" aria-label="Next hours">{hrs}</ol></div></header>')


def foot(text='Updated 19:43 · Data from Entur · Weather from MET Norway'):
    return f'<footer class="b-foot">{text}</footer>'


DIVIDER = ('<div class="os-divider" role="separator" aria-orientation="horizontal" aria-label="Drag to resize" '
           'aria-valuemin="0" aria-valuemax="100" aria-valuenow="55" tabindex="0"><span class="grip"></span></div>')


def split(*parts):
    return f'<div class="os-split">{"".join(parts)}</div>'


def app(*parts, overlay=""):
    return f'<div class="app os-app"><div class="board os-board">{"".join(parts)}</div>{overlay}</div>'


def state(sid, label, trigger, body, note=None):
    n = f' data-note="{note}"' if note else ""
    return f'<div class="v-state" data-state="{sid}" data-label="{label}" data-trigger="{trigger}"{n}>\n{body}\n</div>\n'


# ---------------------------------------------------------------- the on-spot board before the ride (sheet background)
def dep(line, mode, dest, time, sub=None, now=False):
    t = '<span class="t-time now">Now</span>' if now else f'<span class="t-time">{time}</span>'
    s = f'<span class="dep-sub">{sub}</span>' if sub else ""
    return (f'<li><a class="dep" href="#" data-goto="onboard/manual/loaded">{pill(line, mode)}<i data-icon="{MODE_IC[mode]}" class="mode"></i>'
            f'<span class="dest"><span>{dest}</span>{s}</span><span></span>{t}</a></li>')


JBT = [dep("1", "metro", "Frognerseteren", "", now=True), dep("30", "bus", "Bygdøy", "4 min"),
       dep("17", "tram", "Rikshospitalet", "6 min"), dep("2", "metro", "Ellingsrudåsen", "7 min", sub="Every ~8 min"),
       dep("31", "bus", "Tonsenhagen", "11 min"), dep("5", "metro", "Sognsvann", "19:56")]


def os_trip(leave, walk, line, mode, frm, arr, dur, soon=None):
    soon_html = f'<small>in {soon} min</small>' if soon else ''
    return (f'<li><a class="trip os-trip{" is-next" if soon else ""}" href="#">'
            f'<span class="tt">{leave}{soon_html}</span>'
            f'<span class="os-legs"><span class="os-leg"><i data-icon="directions_walk"></i>{walk} min<i data-icon="arrow_forward" class="os-arrow"></i>'
            f'{pill(line, mode, True)}<span class="truncate">from {frm}</span></span>'
            f'<span class="os-arr">arr. {arr}</span></span><span class="dur">{dur}</span></a></li>')


def dest(name, rows, cls=""):
    return (f'<section class="os-dest{cls}" aria-label="To {name}"><h3><i data-icon="flag"></i>To {name}</h3>'
            f'<ul class="trips">{"".join(rows)}</ul></section>')


def os_board(overlay="", status=""):
    routes = ('<section class="os-routes"><h2 class="os-label">Routes</h2>'
              + dest("Lillestrøm stasjon", [os_trip("19:49", 9, "R14", "train", "Oslo S", "20:04", "21 min", soon=6),
                                            os_trip("19:56", 9, "L1", "train", "Oslo S", "20:17", "34 min")])
              + dest("Majorstuen", [os_trip("19:44", 1, "3", "metro", "Jernbanetorget", "19:52", "9 min", soon=1),
                                    os_trip("19:47", 1, "5", "metro", "Jernbanetorget", "19:55", "12 min")])
              + '</section>')
    stop = ('<section class="stop os-stop"><header class="s-head"><h3><button class="s-pick">Jernbanetorget<i data-icon="expand_more"></i></button></h3>'
            '<span class="s-sub"><i data-icon="near_me" class="ic-sm"></i>240 m · Oslo</span></header>'
            f'<ul class="deps">{"".join(JBT)}</ul></section>')
    return app(header(), status, split(routes, DIVIDER, stop), foot(), overlay=overlay)


# ---------------------------------------------------------------- on board
STOPS2 = [("19:41", "Jernbanetorget"), ("19:44", "Grønland"), ("19:46", "Tøyen"), ("19:48", "Ensjø"), ("19:50", "Helsfyr"),
          ("19:52", "Brynseng"), ("19:54", "Hellerud"), ("19:56", "Tveita"), ("19:57", "Haugerud"), ("19:59", "Trosterud"),
          ("20:00", "Lindeberg"), ("20:02", "Furuset"), ("20:05", "Ellingsrudåsen")]


def off_tag(text, cls=""):
    return f'<span class="ob-off{cls}"><i data-icon="logout" class="ic-sm"></i>{text}</span>'


def ride_stops(next_idx=1, offs=None, next_note="Next stop · in 1 min", late=None):
    offs = offs or {}
    rows = []
    for i, (t, n) in enumerate(STOPS2):
        cls = ["tl", "rail-metro"]
        if i == 0: cls.append("first")
        if i == len(STOPS2) - 1: cls.append("last")
        if i < next_idx: cls.append("past")
        if i == next_idx: cls += ["current", "next"]
        what = f'<b>{n}</b>'
        if i == 0: what += '<span>You got on 19:41</span>'
        if i == next_idx: what += f'<span class="ps-now"><i data-icon="subway" class="ic-sm"></i>{next_note}</span>'
        if i in offs: what += off_tag(offs[i])
        if i == len(STOPS2) - 1: what += '<span>Last stop</span>'
        tm = t
        if late and i >= next_idx:
            h, m = map(int, t.split(":")); m += late; h += m // 60; m %= 60
            tm = f'<s class="planned">{t}</s><span class="late-time">{h:02d}:{m:02d}</span>'
        rows.append(f'<li class="{" ".join(cls)}"><span class="tm">{tm}</span><span class="rail"><i class="dot"></i></span>'
                    f'<span class="what">{what}</span><span></span></li>')
    return f'<ol class="timeline ob-stops" aria-label="Stops ahead">{"".join(rows)}</ol>'


def ride_panel(body=None, sub='<i data-icon="sensors" class="ic-sm"></i>On board · Live', note=""):
    inner = body if body is not None else ride_stops(offs={1: "Get off here for Lillestrøm stasjon, Majorstuen"})
    return ('<section class="stop os-stop ob-ride" aria-label="Your ride">'
            '<header class="s-head ob-head">' + pill("2", "metro") +
            '<div class="ob-title"><h3>Ellingsrudåsen</h3>'
            f'<span class="s-sub">{sub}</span></div>'
            '<button class="btn text ob-gotoff" data-goto="onboard/main/ended"><i data-icon="logout"></i>I got off</button>'
            f'</header>{note}{inner}</section>')


def ob_trip(off_time, off_at, legs, arr, dur, *, next_stop=False):
    """A route from on board: where and when to get off leads; the first line is what comes after."""
    small = "Next stop" if next_stop else "Stay on"
    lead = f'<span class="tt">{off_time}<small>{small}</small></span>'
    chain = []
    for kind, *a in legs:
        if kind == "ride":
            line, mode, text = a
            chain.append(f'{pill(line, mode, True)}<span class="truncate">{text}</span>')
        elif kind == "walk":
            chain.append(f'<i data-icon="directions_walk"></i>{a[0]} min')
        elif kind == "arrive":
            chain.append('<i data-icon="flag"></i>Arrive')
    sep = '<i data-icon="arrow_forward" class="os-arrow"></i>'
    lbl = f'Get off at {off_at} {off_time}, then {", ".join(k for k, *_ in legs)}, arrive {arr}, {dur}'
    return (f'<li><a class="trip os-trip ob-trip{" is-next" if next_stop else ""}" href="#" data-goto="onboard/trip/get-off" aria-label="{lbl}">'
            f'{lead}<span class="os-legs"><span class="os-leg ob-off-at"><i data-icon="logout"></i>Off at <b>{off_at}</b></span>'
            f'<span class="os-leg">{sep.join(chain)}</span>'
            f'<span class="os-arr">arr. {arr}</span></span><span class="dur">{dur}</span></a></li>')


LILL_OB = [ob_trip("19:44", "Grønland", [("walk", 6), ("ride", "R14", "train", "from Oslo S")],
                   "20:04", "21 min", next_stop=True),
           ob_trip("19:50", "Helsfyr", [("ride", "110", "bus", "towards Lillestrøm")],
                   "20:22", "39 min")]
MAJ_OB = [ob_trip("19:44", "Grønland", [("ride", "3", "metro", "back towards Kolsås")],
                  "19:55", "12 min", next_stop=True),
          ob_trip("19:46", "Tøyen", [("ride", "5", "metro", "towards Sognsvann")],
                  "19:58", "15 min")]


def ob_routes(lill=LILL_OB, maj=MAJ_OB):
    return ('<section class="os-routes"><h2 class="os-label">Routes from ' + pill("2", "metro", True) + ' on board</h2>'
            + dest("Lillestrøm stasjon", lill) + dest("Majorstuen", maj) + '</section>')


def ob_board(*, status="", note="", panel=None, routes=None, overlay="", footer=None):
    return app(header(), status, split(routes or ob_routes(), DIVIDER, panel or ride_panel(note=note)),
               footer or foot(), overlay=overlay)


main = []
main.append(state("riding", "On board", "The user picked metro 2 in “Which line are you on?”",
    ob_board(),
    "Routes are planned from the next stop at the time the metro gets there, so “stay on” and “get off” are both in "
    "the answer. Each row leads with where and when to get off; “Stay on” marks a ride that keeps the current line past the next stop. "
    "The stop panel becomes the ride: stops ahead, the next one marked, the stops where a route gets off tagged. "
    "“I got off” ends the ride at once."))
main.append(state("timetable", "No GPS (underground)", "No fix for 60 s while on board, e.g. in the metro tunnel",
    ob_board(panel=ride_panel(sub='<i data-icon="schedule" class="ic-sm"></i>On board · following the timetable',
                              body=ride_stops(next_idx=2, next_note="Next stop · in 2 min", offs={})),
             routes=ob_routes(LILL_OB[1:], [ob_trip("19:46", "Tøyen", [("ride", "5", "metro", "towards Sognsvann")],
                                                    "19:58", "15 min", next_stop=True)])),
    "Without fixes the next stop moves on by the live expected times, so the ride keeps working underground. "
    "The sub-line says so instead of “Live”; no warning, since nothing is wrong. Here Grønland has passed, so its routes dropped off."))
main.append(state("delayed", "Ride delayed", "The metro is 3 minutes late on its real-time times",
    ob_board(panel=ride_panel(body=ride_stops(late=3, next_note="Next stop · in 4 min", offs={1: "Get off here for Lillestrøm stasjon, Majorstuen"})),
             routes=ob_routes(
                 [ob_trip("19:47", "Grønland", [("walk", 6), ("ride", "L1", "train", "from Oslo S")], "20:17", "34 min", next_stop=True),
                  ob_trip("19:53", "Helsfyr", [("ride", "110", "bus", "towards Lillestrøm")], "20:37", "54 min")],
                 [ob_trip("19:47", "Grønland", [("ride", "3", "metro", "back towards Kolsås")], "19:58", "15 min", next_stop=True),
                  ob_trip("19:49", "Tøyen", [("ride", "5", "metro", "towards Sognsvann")], "20:01", "18 min")])),
    "Times use the delay pattern from departures: planned struck through, expected in the late colour. Routes are re-planned from the expected times: "
    "at 19:47 the 19:53 R14 can no longer be reached on foot, so Lillestrøm now goes by the L1."))
main.append(state("offline", "Offline", "No connection; times last updated 19:38",
    ob_board(status=('<div class="callout warning" role="status"><i data-icon="wifi_off"></i><div class="body">'
                     '<strong>No internet — times are from 19:38</strong>Your ride keeps following the timetable. Routes update when you’re back online.</div></div>'),
             footer=foot('<span class="warn"><i data-icon="wifi_off" class="ic-sm"></i>Updated 19:38</span> · Data from Entur')),
    "T4 as on the on-spot board. The cached routes stay readable; the next stop still moves on by the last known times."))
main.append(state("ended", "Ride ended", "“I got off”, or the app saw the user walking away from the line",
    os_board(overlay=('<div class="snackbar-host ps-snack"><div class="snackbar" role="status"><span class="msg">Ride on metro 2 ended</span>'
                      '<button class="btn text" data-state-to="riding">Undo</button></div></div>')),
    "Back to the on-spot board from where the user is. Ends by itself when the journey passed its last stop, the user is more than 400 m off "
    "the line for 2 min, or walks near one of its stops for 2 min. The snackbar offers Undo for 8 s, since an automatic end can be wrong."))


# ---------------------------------------------------------------- the question
def sheet(hid, title, sub, body, foot_html="", cls=""):
    return ('<div class="overlay sheet-overlay os-sheet ob-sheet" data-overlay data-static role="presentation">'
            f'<div class="sheet {cls}" role="dialog" aria-modal="true" aria-labelledby="{hid}">'
            f'<div class="sheet-head"><div class="grow"><h2 id="{hid}">{title}</h2><span class="sub">{sub}</span></div></div>'
            f'{body}{foot_html}</div></div>')


def cand(line, mode, dest, sub, goto="onboard/main/riding"):
    return (f'<li><button class="os-opt ob-cand" data-goto="{goto}">{pill(line, mode)}'
            f'<span class="text"><span class="os-opt-name">{dest}</span><span class="os-opt-sub">{sub}</span></span>'
            f'<i data-icon="chevron_right" class="ob-chev"></i></button></li>')


OTHER = ('<li><button class="os-opt ob-other" data-goto="onboard/other/loaded"><i data-icon="search" class="ob-lead"></i>'
         '<span class="text"><span class="os-opt-name">Other line…</span><span class="os-opt-sub">Pick from what left nearby</span></span>'
         '<i data-icon="chevron_right" class="ob-chev"></i></button></li>')
NOT_ON = '<div class="sheet-foot ob-foot"><button class="btn text" data-goto="onspot/main/loaded">Not on transport</button></div>'
SUB = "You’re moving fast. Pick your line to see routes from on board."

ask = []
hid = uid("ob-q")
ask.append(state("candidates", "Several lines fit", "Moving faster than 4 m/s for 10 s after leaving Jernbanetorget; three journeys fit",
    os_board(sheet(hid, "Which line are you on?", SUB,
        '<ul class="os-opts ob-cands" aria-label="Lines that fit">'
        + cand("2", "metro", "Ellingsrudåsen", "Left Jernbanetorget 19:41")
        + cand("3", "metro", "Mortensrud", "Left Jernbanetorget 19:42")
        + cand("5", "metro", "Vestli", "Left Jernbanetorget 19:39")
        + OTHER + '</ul>', NOT_ON)),
    "Bottom sheet, asked once per ride. Best fit first: journeys that left the stop the user was at, then ones whose position matches the last fixes. "
    "Lines sharing a tunnel or a road can’t be told apart by position, which is why the user is asked. Tapping a line starts the ride and closes the sheet. "
    "“Not on transport” (or dragging the sheet down) declines: it is not asked again until the user has walked (a walking bout, as the walking pace detects) "
    "and at least 15 min have passed, so a car stuck in traffic asks once per trip. Settings › On board › “Ask which line I’m on” turns the question off."))
hid = uid("ob-q")
ask.append(state("one", "One line fits", "Only one journey runs along the user’s way (e.g. after the lines split east of Tøyen)",
    os_board(sheet(hid, "Are you on metro 2?", "Towards Ellingsrudåsen · passed Helsfyr 19:50",
        '<div class="ob-one">' + pill("2", "metro") + '<span><b>Ellingsrudåsen</b><span class="os-opt-sub">Matches your way for the last 2 min</span></span></div>'
        '<div class="actions-row ob-yes"><button class="btn" data-goto="onboard/main/riding"><i data-icon="check"></i>Yes, I’m on it</button>'
        '<button class="btn outline" data-goto="onboard/other/loaded">Another line</button></div>', NOT_ON)),
    "Still a question, never assumed: a wrong line gives wrong routes. One tap to confirm."))
hid = uid("ob-q")
skel = ('<li><div class="os-opt"><span class="skeleton" style="width:44px;height:28px"></span><span class="text"><span class="skeleton line" style="width:55%;height:14px"></span>'
        '<span class="skeleton line" style="width:35%"></span></span></div></li>')
ask.append(state("searching", "Looking for lines", "Vehicle speed detected; candidates not back from Entur yet (about a second)",
    os_board(sheet(hid, "Which line are you on?", "Looking for lines along your way…",
        f'<ul class="os-opts ob-cands" aria-busy="true">{skel * 3}{OTHER}</ul>', NOT_ON)),
    "The sheet opens only once candidates are back when that takes under a second; this state covers a slow network. “Other line…” works at once."))
hid = uid("ob-q")
ask.append(state("none", "No line fits", "Moving fast, but no journey near the user matches (e.g. in a car or a taxi)",
    os_board(sheet(hid, "Which line are you on?", SUB,
        '<div class="panel-msg"><i data-icon="help"></i><strong>Couldn’t tell which line</strong>'
        '<span>No departure near you matches your way.</span></div>'
        f'<ul class="os-opts ob-cands">{OTHER}</ul>', NOT_ON)),
    "Empty, not an error. Shown only when moving fast for over a minute with no match, so a car ride asks once and is declined once."))

# ---------------------------------------------------------------- other line
def left(time, line, mode, dest, frm):
    return (f'<li><button class="os-opt ob-cand" data-goto="onboard/main/riding"><span class="ob-time">{time}</span>{pill(line, mode)}'
            f'<span class="text"><span class="os-opt-name">{dest}</span><span class="os-opt-sub">from {frm}</span></span></button></li>')


other = []
hid = uid("ob-o")
other.append(state("loaded", "Loaded", "“Other line…” in the question",
    os_board(sheet(hid, "Other line", "Left the stops you passed in the last 10 min",
        '<div class="section-label">Jernbanetorget</div><ul class="os-opts ob-cands">'
        + left("19:42", "3", "metro", "Mortensrud", "Jernbanetorget") + left("19:41", "2", "metro", "Ellingsrudåsen", "Jernbanetorget")
        + left("19:40", "31", "bus", "Tonsenhagen", "Jernbanetorget") + left("19:39", "5", "metro", "Vestli", "Jernbanetorget")
        + left("19:38", "17", "tram", "Grefsen stasjon", "Jernbanetorget") + '</ul>'
        '<div class="section-label">Oslo S</div><ul class="os-opts ob-cands">'
        + left("19:40", "R14", "train", "Kongsvinger", "Oslo S") + left("19:37", "L1", "train", "Lillestrøm", "Oslo S") + '</ul>',
        '<div class="sheet-foot ob-foot"><button class="btn text" data-goto="onboard/ask/candidates"><i data-icon="arrow_back"></i>Back</button></div>', cls="ob-tall")),
    "Newest first per stop, the stop the user was at first. Covers the cases detection can’t: a line it ranked low, or a ride started underground."))

# ---------------------------------------------------------------- manual entry from a departure
manual = []
hid = uid("ob-m")
stops = "".join(
    f'<li class="tl rail-metro{" first here" if i == 0 else ""}{" last" if i == 5 else ""}"><span class="tm">{t}</span><span class="rail"><i class="dot"></i></span>'
    f'<span class="what"><b>{n}</b>{"<span>You board here</span>" if i == 0 else ""}</span><span></span></li>'
    for i, (t, n) in enumerate(STOPS2[:5] + [STOPS2[-1]]))
manual.append(state("loaded", "Departure details", "Tap metro 2 in the on-spot stop panel, as it leaves",
    os_board('<div class="overlay sheet-overlay os-sheet" data-overlay data-static role="presentation">'
             f'<div class="sheet ps-sheet" role="dialog" aria-modal="true" aria-labelledby="{hid}">'
             f'<div class="sheet-head">{pill("2", "metro")}<div class="grow"><h2 id="{hid}">Ellingsrudåsen</h2><span class="sub">From Jernbanetorget · Platform 2</span></div>'
             '<button class="icon-btn" aria-label="Close" data-goto="onspot/main/loaded"><i data-icon="close"></i></button></div>'
             '<div class="ps-when"><span class="ps-count">Now</span><span class="ps-when-meta"><span class="row"><b class="num">19:41</b>'
             '<span class="live"><i data-icon="sensors" class="ic-sm"></i>Live</span></span><span class="muted">Every ~8 min</span></span></div>'
             '<div class="actions-row"><button class="btn secondary" data-goto="onboard/main/riding"><i data-icon="subway"></i>I’m on this one</button></div>'
             '<p class="ps-hint">Shows routes from on board, as if you’d picked it when asked.</p>'
             f'<div class="section-label">Stops for the 19:41 departure</div><ol class="timeline ps-stops">{stops}</ol></div></div>'),
    "On-spot mode only, for a departure leaving within 5 min before or after now. The manual way in when nothing was detected."))

# ---------------------------------------------------------------- trip from on board
trip = []
hid = uid("ob-t")
def tl(time, what, *, cls="", tail="<span></span>"):
    return f'<li class="tl {cls}"><span class="tm">{time}</span><span class="rail"><i class="dot"></i></span><span class="what">{what}</span>{tail}</li>'
LIVE = '<span><span class="live"><i data-icon="sensors" class="ic-sm"></i>Live</span></span>'
rows = [
    tl("19:41", f'<b>Jernbanetorget</b><span class="ps-line">{pill("2", "metro", True)} towards Ellingsrudåsen</span>'
       '<span class="ps-now"><i data-icon="subway" class="ic-sm"></i>You’re on board · 1 stop to go</span>', cls="first rail-metro current", tail=LIVE),
    tl("19:44", '<b>Grønland</b>' + off_tag("Get off"), cls="rail-metro"),
    tl("19:44", '<b>Grønland</b><span class="row"><i data-icon="directions_walk" class="ic-sm"></i>Walk 6 min to Oslo S</span>', cls="walk"),
    tl("19:53", f'<b>Oslo S</b><span class="ps-line">{pill("R14", "train", True)} towards Kongsvinger · Platform 4</span><span class="row">11 min · 1 stop</span>',
       cls="rail-train", tail=LIVE),
    tl("20:04", '<b>Lillestrøm stasjon</b><span>Arrive</span>', cls="last rail-train"),
]
trip.append(state("get-off", "Get off and change", "Tap the first Lillestrøm route on the on-board board",
    ob_board(overlay=('<div class="overlay sheet-overlay os-sheet" data-overlay data-static role="presentation">'
        f'<div class="sheet ps-sheet" role="dialog" aria-modal="true" aria-labelledby="{hid}">'
        f'<div class="sheet-head"><div class="grow"><h2 id="{hid}">To Lillestrøm stasjon</h2><span class="sub">Get off 19:44 · 21 min · arr. 20:04</span></div>'
        '<button class="icon-btn" aria-label="Close" data-goto="onboard/main/riding"><i data-icon="close"></i></button></div>'
        f'<div class="leg-summary ps-legsum">{pill("2", "metro", True)}<i data-icon="chevron_right"></i><i data-icon="directions_walk"></i>6 min'
        f'<i data-icon="chevron_right"></i>{pill("R14", "train", True)}<span class="ps-dot">·</span>1 change</div>'
        f'<ol class="timeline ps-trip">{"".join(rows)}</ol>'
        '<div class="sheet-foot"><button class="btn block" data-goto="journeys/rationale/android"><i data-icon="notifications"></i>Notify me about this journey</button></div>'
        '</div></div>')),
    "The trip starts on board: the first leg is the current ride, marked “You’re on board”, with no walk or wait before it. "
    "Following it is the user’s choice, as from any route; its first alert is “Get off at the next stop”."))

html = f'''<!-- Generated by tools/gen_onboard.py. -->
<section class="v-page" data-page="onboard" data-title="On board" data-group="On the spot">
  <h1>On board</h1>
  <p class="v-lead">In on-spot mode, when the device moves faster than 4 m/s, the app asks which line the user is on. Once picked, routes are planned from the vehicle and the stop panel shows the ride. Primary question: <b>“Where do I get off, and what then?”</b></p>
  <article class="v-screen" data-screen="ask" data-title="Which line are you on?" data-purpose="Primary action: pick the line you are riding. Bottom sheet on phone, side sheet on wide screens.">
{"".join(ask)}  </article>
  <article class="v-screen" data-screen="main" data-title="On-board board" data-purpose="Primary question: where and when do I get off for each saved destination? Routes from on board above, the ride’s stops below.">
{"".join(main)}  </article>
  <article class="v-screen" data-screen="trip" data-title="Route from on board" data-purpose="Primary question: what happens after I get off?">
{"".join(trip)}  </article>
  <article class="v-screen" data-screen="other" data-title="Other line" data-purpose="Primary action: pick the line when detection did not offer it.">
{"".join(other)}  </article>
  <article class="v-screen" data-screen="manual" data-title="I’m on this one" data-purpose="Primary action: start a ride by hand from a departure’s details.">
{"".join(manual)}  </article>
</section>
'''
open(OUT, "w").write(html)
print("ok", len(html))
