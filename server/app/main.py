import asyncio
import hmac
import json
import os
import tempfile
import time
from contextlib import asynccontextmanager
from html import escape
from urllib.parse import quote

from fastapi import Depends, FastAPI, HTTPException, Query, Request, Response
from fastapi.responses import FileResponse, HTMLResponse, StreamingResponse
from starlette.background import BackgroundTask

from .config import Config
from .ratelimit import FixedWindowLimiter
from .storage import Storage


# ---- Brand: the "Y2" logo — a rounded square split into the 4 Game Boy
# tones, ringed by a continuous circle of 4 arcs, each arc carrying the
# opposite quadrant's color (a lens inverts the image). The geometry is
# shared; the colors are injected per use: fixed hex for the favicon data
# URI, CSS variables for the inline mark so it follows the palette. ----

_LOGO_HEX = {"white": "#ffffff", "light": "#aaaaaa", "dark": "#555555", "black": "#000000"}
_LOGO_QUADS = ((3, 3), (57, 3), (3, 57), (57, 57))  # TL, TR, BL, BR
_LOGO_ARCS = (
    "M21.6,54 A32.4,32.4 0 0 1 54,21.6",
    "M54,21.6 A32.4,32.4 0 0 1 86.4,54",
    "M86.4,54 A32.4,32.4 0 0 1 54,86.4",
    "M54,86.4 A32.4,32.4 0 0 1 21.6,54",
)
_LOGO_ARC_TONES = ("black", "dark", "white", "light")  # opposite quadrant's tone


def _logo_body(color) -> str:
    """The Y2 logo body; color(tone) returns the CSS color of the Game Boy
    tone 'white'/'light'/'dark'/'black'."""
    quads = "".join(
        f"<rect x='{x}' y='{y}' width='54' height='54' fill='{color(tone)}'/>"
        for (x, y), tone in zip(_LOGO_QUADS, ("white", "light", "dark", "black"))
    )
    arcs = "".join(
        f"<path d='{path}' fill='none' stroke='{color(tone)}' stroke-width='4.9'/>"
        for path, tone in zip(_LOGO_ARCS, _LOGO_ARC_TONES)
    )
    return (
        "<defs><clipPath id='logo-clip'>"
        "<rect x='3' y='3' width='102' height='102' rx='24'/></clipPath></defs>"
        f"<g clip-path='url(#logo-clip)'>{quads}</g>"
        f"<g fill='none' stroke-width='4.9'>{arcs}</g>"
    )


# Static default (bw palette); the palette script re-targets the link and
# regenerates the href from the active tones on every change.
_FAVICON_LINK = (
    "<link id='favlink' rel='icon' type='image/svg+xml' href='data:image/svg+xml,"
    + quote(
        "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 108 108'>"
        + _logo_body(_LOGO_HEX.__getitem__) + "</svg>"
    )
    + "'>"
)


def _logo_mark(size: int = 24) -> str:
    """The brand mark inline; decorative, the adjacent title names the
    product. Tones ride the CSS variables, so the mark follows the
    active palette."""
    return (
        f"<svg viewBox='0 0 108 108' width='{size}' height='{size}' aria-hidden='true' "
        f"style='vertical-align:-{round(size / 6)}px;margin-right:.4rem'>"
        + _logo_body(lambda tone: f"var(--gb-{tone})")
        + "</svg>"
    )


# ---- The 57 base palettes of the app (res/raw/palettes.json), embedded as
# data so the admin carries the same palette selector as the conference
# deck. c = [white, light, dark, black] tones. ---------------------------

_PALS = [
    ("bw", "Black & White", "#ffffff", "#aaaaaa", "#555555", "#000000"),
    ("dmg", "Original Game Boy", "#9bbc0f", "#77a112", "#306230", "#0f380f"),
    ("gbpocket", "Game Boy Pocket", "#c4cfa1", "#8b956d", "#4d533c", "#1f1f1f"),
    ("bgb", "BGB Emulator", "#e0f8d0", "#88c070", "#346856", "#081820"),
    ("gbli", "Game Boy Light", "#1ddece", "#19c7b3", "#16a596", "#0b7a6d"),
    ("grafixkidgray", "Grafixkid Gray", "#e0dbcd", "#a89f94", "#706b66", "#2b2b26"),
    ("grafixkidgreen", "Grafixkid Green", "#dbf4b4", "#abc396", "#7b9278", "#4c625a"),
    ("blackzero", "Game Boy (Black Zero)", "#7e8416", "#577b46", "#385d49", "#2e463d"),
    ("gbcjp", "GBC Splash Up (PocketCamera, JP)", "#ffffff", "#ffad63", "#833100", "#000000"),
    ("gbcua", "GBC Splash Up+A", "#ffffff", "#ff8f84", "#943a3a", "#000000"),
    ("gbcub", "GBC Splash Up+B", "#ffe7c5", "#ce9c85", "#846b29", "#5b3109"),
    ("gbcl", "GBC Splash Left", "#ffffff", "#65a49b", "#0000fe", "#000000"),
    ("gbcla", "GBC Splash Left+A", "#ffffff", "#8b8cde", "#53528c", "#000000"),
    ("gbclb", "GBC Splash Left+B", "#ffffff", "#a5a5a5", "#525252", "#000000"),
    ("gbcd", "GBC Splash Down", "#ffffa5", "#fe9494", "#9394fe", "#000000"),
    ("gbcda", "GBC Splash Down+A", "#ffffff", "#ffff00", "#fe0000", "#000000"),
    ("gbcdb", "GBC Splash Down+B", "#ffffff", "#ffff00", "#7d4900", "#000000"),
    ("gbcr", "GBC Splash Right", "#ffffff", "#51ff00", "#ff4200", "#000000"),
    ("gbceuus", "GBC Splash Right+A (Camera, EU/US)", "#ffffff", "#7bff30", "#0163c6", "#000000"),
    ("gbcrb", "GBC Splash Right+B", "#000000", "#008486", "#ffde00", "#ffffff"),
    ("cybl", "Cyanide Blues", "#9efbe3", "#21aff5", "#1e4793", "#0e1e3d"),
    ("aqpp", "Audi Quattro Pikes Peak", "#ebeee7", "#868779", "#fa2b25", "#2a201e"),
    ("wtfp", "Waterfront Plaza", "#cecece", "#6f9edf", "#42678e", "#102533"),
    ("chig", "Childhood in Greenland", "#d0d058", "#a0a840", "#708028", "#405010"),
    ("rcs", "Rusted City Sign", "#edb4a1", "#a96868", "#764462", "#2c2137"),
    ("fsil", "Floyd Steinberg in Love", "#eaf5fa", "#5fb1f5", "#d23c4e", "#4c1c2d"),
    ("shzol", "Space Haze Overload", "#f8e3c4", "#cc3495", "#6b1fb1", "#0b0630"),
    ("tdoyc", "The death of Yung Columbus", "#b5ff32", "#ff2261", "#462917", "#1d1414"),
    ("cfp", "Caramel Fudge Paranoia", "#cf9255", "#cf7163", "#b01553", "#3f1711"),
    ("sfh", "Sunflower Holidays", "#ffff55", "#ff5555", "#881400", "#000000"),
    ("dhg", "Deep Haze Green", "#a1d909", "#467818", "#27421f", "#000000"),
    ("yirl", "Youth Ikarus reloaded", "#cef7f7", "#f78e50", "#9e0000", "#1e0000"),
    ("cctr", "Candy Cotton Tower Raid", "#e6aec4", "#e65790", "#8f0039", "#380016"),
    ("d2kr", "Dune 2000 remastered", "#fbf1cd", "#c09e7d", "#725441", "#000000"),
    ("shmgy", "Super Hyper Mega Gameboy", "#f7e7c6", "#d68e49", "#a63725", "#331e50"),
    ("llawk", "Links late Awakening", "#ffffb5", "#7bc67b", "#6b8c42", "#5a3921"),
    ("cga1", "CGA Palette Crush 1", "#ffffff", "#55ffff", "#ff55ff", "#000000"),
    ("cga2", "CGA Palette Crush 2", "#ffffff", "#55ffff", "#ff5555", "#000000"),
    ("marmx", "Metroid Aran remixed", "#aedf1e", "#047e60", "#b62558", "#2c1700"),
    ("slmem", "Starlit Memories", "#869ad9", "#6d53bd", "#6f2096", "#4f133f"),
    ("datn", "Drowning at night", "#a9b0b3", "#586164", "#20293f", "#030c22"),
    ("tsk", "The starry knight", "#f5db37", "#37cae5", "#0f86b6", "#123f77"),
    ("ppr", "Purple Rain", "#adfffc", "#8570b2", "#ff0084", "#68006a"),
    ("cmyk", "CMYKeystone", "#ffff00", "#0be8fd", "#fb00fa", "#373737"),
    ("vb85", "Virtual Boy 1985", "#ff0000", "#db0000", "#520000", "#000000"),
    ("azc", "Azure Clouds", "#47ff99", "#32b66d", "#124127", "#000000"),
    ("gelc", "Golden Elephant Curry", "#ff9c00", "#c27600", "#4f3000", "#000000"),
    ("roga", "Romero’s Garden", "#ebc4ab", "#649a57", "#574431", "#323727"),
    ("kditw", "Knee-Deep in the Wood", "#fffe6e", "#d5690f", "#3c3ca9", "#2c2410"),
    ("dimwm", "Dies ist meine Wassermelone", "#ffdbcb", "#f27d7a", "#558429", "#222903"),
    ("spezi", "My Friend from Bavaria", "#feda1b", "#df7925", "#b60077", "#382977"),
    ("ffs", "Flowerfeldstraße", "#e9d9cc", "#c5c5ce", "#75868f", "#171f62"),
    ("banana", "There’s always money", "#fdfe0a", "#fed638", "#977b25", "#221a09"),
    ("hipster", "Artistic Caffeinated Lactose", "#fdfef5", "#dea963", "#9e754f", "#241606"),
    ("nc", "Nortorious Comandante", "#fcfe54", "#54fefc", "#04aaac", "#0402ac"),
    ("glmo", "Glowing Mountains", "#ffbf98", "#a1a8b8", "#514f6c", "#2f1c35"),
    ("tpa", "Tramonto al Parco degli Acquedotti", "#f3c677", "#e64a4e", "#912978", "#0c0a3e"),
]
_PALS_JSON = json.dumps(
    [{"n": n, "name": name, "c": [a, b, c, d]} for n, name, a, b, c, d in _PALS],
    ensure_ascii=False,
)


# ---- Admin theme: the conference deck's DNA — the 4 Game Boy grays, the
# DMG green accent, dark cards with a colored left border. The palette
# picker retints every variable live. Shared by all admin pages. --------

_ADMIN_THEME_CSS = '''/* Deck theme: 4 Game Boy grays + DMG green accent on dark cards. */
:root{--gb-white:#ffffff;--gb-light:#aaaaaa;--gb-dark:#555555;--gb-black:#0d0d0d;--dmg:#9bbc0f;--bg:#0b0e0c;--card:#171a17;--line:#2a2e2a;--text:#cfcfcf;--hint:#3a3f3a}
body{font-family:system-ui,sans-serif;background:var(--bg);color:var(--text)}
a{color:var(--dmg)}
nav a{margin-right:1rem;color:var(--gb-light);text-decoration:none}
nav a:hover{color:var(--dmg)}
.kicker{font-size:.78rem;letter-spacing:4px;text-transform:uppercase;color:var(--dmg);font-weight:600;margin-bottom:.3rem}
h1{font-size:1.4rem;color:var(--gb-white)}
h2{font-size:1.1rem;margin-top:2rem;color:var(--gb-white)}
code,pre{font-family:Consolas,"Cascadia Mono",ui-monospace,monospace}
code{color:var(--dmg)}
input,select,button{background:var(--card);border:1px solid var(--line);color:var(--text);border-radius:6px;padding:.3rem .5rem;font:inherit}
button{cursor:pointer;color:var(--dmg)}
button:hover{border-color:var(--dmg)}
details summary{cursor:pointer;color:var(--gb-light)}
details summary:hover{color:var(--dmg)}
/* Palette picker: the floating phone button and its panel, like the deck */
#palbtn{position:fixed;right:18px;bottom:40px;z-index:15;width:44px;height:44px;display:flex;align-items:center;justify-content:center;border-width:2px;border-radius:10px}
#palbtn svg{width:24px;height:24px}
#palpop{position:fixed;right:18px;bottom:96px;z-index:15;display:none;background:var(--bg);border:1px solid var(--line);border-radius:12px;padding:14px;width:380px;max-height:52vh}
#palpop.on{display:block}
#palpop h4{color:var(--dmg);font-size:13px;letter-spacing:2px;text-transform:uppercase;margin-bottom:10px}
#palpop .palgrid{display:grid;grid-template-columns:repeat(2,1fr);gap:10px;overflow-y:auto;max-height:calc(52vh - 60px);padding-right:10px}
#palpop .palgrid::-webkit-scrollbar{width:8px}
#palpop .palgrid::-webkit-scrollbar-thumb{background:var(--line);border-radius:4px}
.pal{display:flex;align-items:center;gap:12px;background:var(--card);border:2px solid var(--line);border-radius:8px;padding:8px 12px;cursor:pointer;text-align:left;color:inherit;font:inherit}
.pal:hover,.pal.sel{border-color:var(--dmg)}
.pal .sw{display:flex;width:64px;height:24px;border-radius:5px;overflow:hidden;flex:0 0 auto}
.pal .sw i{flex:1}
.pal .nm{font-size:14px;color:var(--gb-light);line-height:1.25}
.pal.sel .nm{color:var(--gb-white)}
'''

# Small-caps eyebrow above every admin page title, like the deck's kicker.
_KICKER = "<div class='kicker'>GBCamera Collector</div>\n"

# The floating phone button + palette panel (markup shared by all pages).
_PAL_PICKER_HTML = """<button id='palbtn' type='button' title='Changer la palette' aria-label='Changer la palette'>
<svg viewBox='0 0 24 24' fill='none' stroke='currentColor' stroke-width='2' stroke-linecap='round' stroke-linejoin='round'>
<rect x='7' y='2' width='10' height='20' rx='2'></rect>
<line x1='10.5' y1='18.5' x2='13.5' y2='18.5'></line>
</svg>
</button>
<div id='palpop'>
<h4>Palette du thème</h4>
<div id='palpopGrid' class='palgrid'></div>
</div>
"""

# The palette engine: same logic as the deck's applyPal/mix/updateFavicon.
_PALETTE_SCRIPT = """<script>
(function () {
  var PALS = """ + _PALS_JSON + """;
  var favlink = document.getElementById("favlink");
  function hex2rgb(h) {
    return [parseInt(h.slice(1, 3), 16), parseInt(h.slice(3, 5), 16), parseInt(h.slice(5, 7), 16)];
  }
  function mix(a, b, t) {
    var A = hex2rgb(a), B = hex2rgb(b);
    function p(x) { var s = x.toString(16); return s.length < 2 ? "0" + s : s; }
    return "#" + p(Math.round(A[0] + (B[0] - A[0]) * t))
                + p(Math.round(A[1] + (B[1] - A[1]) * t))
                + p(Math.round(A[2] + (B[2] - A[2]) * t));
  }
  function cssVar(name) {
    return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  }
  /* Favicon: the Y2 mark (quadrants + inverted-arc ring), re-generated in
     SVG from the active tones on every palette change. */
  function updateFavicon() {
    if (!favlink) return;
    var c = ["--gb-white", "--gb-light", "--gb-dark", "--gb-black"].map(cssVar);
    var svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">'
      + '<defs><clipPath id="r"><rect x="3" y="3" width="102" height="102" rx="24"/></clipPath></defs>'
      + '<g clip-path="url(#r)">'
      + '<rect x="3" y="3" width="54" height="54" fill="' + c[0] + '"/>'
      + '<rect x="57" y="3" width="54" height="54" fill="' + c[1] + '"/>'
      + '<rect x="3" y="57" width="54" height="54" fill="' + c[2] + '"/>'
      + '<rect x="57" y="57" width="54" height="54" fill="' + c[3] + '"/>'
      + '</g>'
      + '<path d="M21.6,54 A32.4,32.4 0 0 1 54,21.6" fill="none" stroke="' + c[3] + '" stroke-width="4.9"/>'
      + '<path d="M54,21.6 A32.4,32.4 0 0 1 86.4,54" fill="none" stroke="' + c[2] + '" stroke-width="4.9"/>'
      + '<path d="M86.4,54 A32.4,32.4 0 0 1 54,86.4" fill="none" stroke="' + c[0] + '" stroke-width="4.9"/>'
      + '<path d="M54,86.4 A32.4,32.4 0 0 1 21.6,54" fill="none" stroke="' + c[1] + '" stroke-width="4.9"/>'
      + '</svg>';
    favlink.href = "data:image/svg+xml," + encodeURIComponent(svg);
  }
  function applyPal(p, save) {
    var c = p.c, r = document.documentElement.style;
    r.setProperty("--gb-white", c[0]);
    r.setProperty("--gb-light", c[1]);
    r.setProperty("--gb-dark", c[2]);
    r.setProperty("--gb-black", c[3]);
    r.setProperty("--bg", c[3]);
    /* The bw palette keeps the DMG green accent, like the deck. */
    r.setProperty("--dmg", p.n === "bw" ? "#9bbc0f" : c[0]);
    r.setProperty("--card", mix(c[3], c[1], .16));
    r.setProperty("--line", mix(c[3], c[1], .30));
    r.setProperty("--text", mix(c[1], c[0], .30));
    r.setProperty("--hint", mix(c[3], c[1], .45));
    Array.prototype.forEach.call(document.querySelectorAll(".pal"), function (el) {
      el.classList.toggle("sel", el.dataset.pal === p.n);
    });
    updateFavicon();
    if (save !== false) { try { localStorage.setItem("gbpal", p.n); } catch (e) {} }
  }
  var pop = document.getElementById("palpop");
  var grid = document.getElementById("palpopGrid");
  var btn = document.getElementById("palbtn");
  if (grid) PALS.forEach(function (p) {
    var b = document.createElement("button");
    b.type = "button"; b.className = "pal"; b.dataset.pal = p.n; b.title = p.name;
    var sw = document.createElement("span"); sw.className = "sw";
    p.c.forEach(function (col) {
      var i = document.createElement("i"); i.style.background = col; sw.appendChild(i);
    });
    var nm = document.createElement("span"); nm.className = "nm"; nm.textContent = p.name;
    b.appendChild(sw); b.appendChild(nm);
    b.addEventListener("click", function (e) {
      e.stopPropagation();
      applyPal(p);
      pop.classList.remove("on");
    });
    grid.appendChild(b);
  });
  if (btn) btn.addEventListener("click", function (e) {
    e.stopPropagation();
    pop.classList.toggle("on");
  });
  document.addEventListener("click", function (e) {
    if (!pop.classList.contains("on")) return;
    if (e.target.closest("#palpop") || e.target.closest("#palbtn")) return;
    pop.classList.remove("on");
  });
  document.addEventListener("keydown", function (e) {
    if (e.key === "Escape") pop.classList.remove("on");
  });
  /* Re-apply the persisted choice (saved under "gbpal", like the deck). */
  var saved = null;
  try { saved = localStorage.getItem("gbpal"); } catch (e) {}
  var init = PALS.filter(function (x) { return x.n === saved; })[0];
  if (init) applyPal(init, false);
})();
</script>
"""


def create_app(config: Config | None = None) -> FastAPI:
    config = config or Config.from_env()
    if not config.ingest_token:
        raise RuntimeError(
            "GBCAM_INGEST_TOKEN must be set (the ingestion token embedded in the app)."
        )
    storage = Storage(config.data_dir)
    limiter = FixedWindowLimiter(config.rate_limit_per_hour)
    # Counts failed admin authentications only; browsing admin pages once
    # logged in never touches it. Same budget as ingestion, keyed by the
    # real client IP, so password guessing gets 429s.
    admin_auth_limiter = FixedWindowLimiter(config.rate_limit_per_hour)

    # ---- Live stream broker (SSE) ------------------------------------------
    # Subscribers are the asyncio queues of open /admin/api/stream responses.
    # Every ingest publishes to them; slow consumers (overfull queue) simply
    # miss messages and catch up on the next summary poll.
    subscribers: set = set()

    def publish(message: dict) -> None:
        for queue in list(subscribers):
            if queue.qsize() > 1000:
                continue
            queue.put_nowait(message)

    @asynccontextmanager
    async def retention_lifespan(_app: FastAPI):
        """Prune old events/reports at startup, then once a day (0 = keep forever)."""
        if not (config.events_retention_days or config.report_retention_days):
            yield
            return

        async def retention_loop() -> None:
            while True:
                # The prune runs in a worker thread, but publish() must stay
                # on the event loop: asyncio.Queue.put_nowait is not
                # thread-safe, so a cross-thread call can leave a subscriber
                # without its wakeup.
                def prune_once() -> tuple[int, int]:
                    events_pruned = storage.prune_events(config.events_retention_days)
                    reports_pruned = storage.prune_reports(config.report_retention_days)
                    return events_pruned, reports_pruned

                events_pruned, reports_pruned = await asyncio.to_thread(prune_once)
                if events_pruned or reports_pruned:
                    publish(
                        {
                            "type": "pruned",
                            "events": events_pruned,
                            "reports": reports_pruned,
                        }
                    )
                await asyncio.sleep(24 * 3600)

        task = asyncio.create_task(retention_loop())
        try:
            yield
        finally:
            task.cancel()

    app = FastAPI(
        title="GBCamera Telemetry Collector",
        docs_url=None,
        redoc_url=None,
        lifespan=retention_lifespan,
    )

    @app.middleware("http")
    async def admin_security_headers(request: Request, call_next):
        """Admin pages are self-contained HTML (inline style and script,
        same-origin fetch and SSE, favicon as an inline data URI), so the
        CSP can stay closed to every other origin."""
        response = await call_next(request)
        if request.url.path == "/admin" or request.url.path.startswith("/admin/"):
            response.headers["X-Content-Type-Options"] = "nosniff"
            response.headers["X-Frame-Options"] = "DENY"
            response.headers["Content-Security-Policy"] = (
                "default-src 'none'; style-src 'unsafe-inline'; "
                "script-src 'unsafe-inline'; connect-src 'self'; img-src data:"
            )
        return response

    def require_token(request: Request) -> None:
        header = request.headers.get("authorization", "")
        expected = "Bearer " + config.ingest_token
        # Byte comparison: compare_digest on str raises TypeError on any
        # non-ASCII byte in the header, turning a bad request into a 500.
        if not hmac.compare_digest(
            header.encode("utf-8", "surrogatepass"),
            expected.encode("utf-8", "surrogatepass"),
        ):
            # Mirror the admin Basic-auth throttling: without this, bearer
            # token guessing is unthrottled because the 401 aborts the
            # request before the per-IP ingest limiter runs.
            allowed, retry_after = admin_auth_limiter.check("token:" + client_ip(request))
            if not allowed:
                raise HTTPException(
                    status_code=429,
                    detail="Too many ingest authentication failures.",
                    headers={"Retry-After": str(retry_after)},
                )
            raise HTTPException(status_code=401, detail="Invalid or missing bearer token.")

    def rate_limit(request: Request) -> None:
        allowed, retry_after = limiter.check(client_ip(request))
        if not allowed:
            raise HTTPException(
                status_code=429,
                detail="Rate limit exceeded.",
                headers={"Retry-After": str(retry_after)},
            )

    def require_admin(request: Request) -> None:
        if not config.admin_password:
            raise HTTPException(status_code=503, detail="Admin disabled: no admin password set.")

        def unauthorized() -> HTTPException:
            allowed, retry_after = admin_auth_limiter.check("admin:" + client_ip(request))
            if not allowed:
                return HTTPException(
                    status_code=429,
                    detail="Too many admin authentication failures.",
                    headers={"Retry-After": str(retry_after)},
                )
            return _admin_unauthorized()

        header = request.headers.get("authorization", "")
        if not header.startswith("Basic "):
            raise unauthorized()
        import base64

        try:
            decoded = base64.b64decode(header[len("Basic "):].strip()).decode("utf-8")
            _, _, password = decoded.partition(":")
        except Exception:
            raise unauthorized()
        if not hmac.compare_digest(
            password.encode("utf-8", "surrogatepass"),
            config.admin_password.encode("utf-8", "surrogatepass"),
        ):
            raise unauthorized()

    def _admin_unauthorized() -> HTTPException:
        return HTTPException(
            status_code=401,
            detail="Unauthorized.",
            headers={"WWW-Authenticate": 'Basic realm="GBCamera Collector"'},
        )

    def client_ip(request: Request) -> str:
        # The collector listens on 127.0.0.1 and the only public path in is
        # the Cloudflare tunnel, so request.client.host is 127.0.0.1 for
        # every public request. The edge sets CF-Connecting-IP (it strips
        # client-supplied values) and cloudflared adds X-Forwarded-For:
        # use those so the rate limit and the IP hash track the real client.
        forwarded = request.headers.get("cf-connecting-ip")
        if forwarded:
            return forwarded.strip()
        forwarded = request.headers.get("x-forwarded-for", "")
        if forwarded:
            return forwarded.split(",")[0].strip()
        return request.client.host if request.client else "unknown"

    @app.get("/healthz")
    def healthz():
        return {"status": "ok"}

    @app.post("/api/v1/reports", status_code=201, dependencies=[Depends(require_token), Depends(rate_limit)])
    async def receive_report(request: Request):
        body = await request.body()
        if len(body) > config.max_report_bytes:
            raise HTTPException(status_code=413, detail="Report exceeds the size limit.")
        try:
            report = json.loads(body)
        except json.JSONDecodeError:
            raise HTTPException(status_code=400, detail="Body is not valid JSON.")
        if not isinstance(report, dict):
            raise HTTPException(status_code=400, detail="Report must be a JSON object.")
        report_version = report.get("report_version")
        if not isinstance(report_version, int):
            raise HTTPException(status_code=400, detail="Missing or invalid report_version.")
        # Section fields are dereferenced as dicts at storage and publish time;
        # a truthy non-dict (e.g. "cartridge": "PHOTO!") would 500 after the
        # JSON file is already written, leaking an orphan report.
        for section in ("application", "android", "reader_firmware", "cartridge"):
            value = report.get(section)
            if value is not None and not isinstance(value, dict):
                raise HTTPException(
                    status_code=400, detail=f"'{section}' must be a JSON object."
                )
        report_id = await asyncio.to_thread(
            storage.store_report, report, client_ip(request)
        )
        publish(
            {
                "type": "report",
                "id": report_id,
                "received_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                "app_version": (report.get("application") or {}).get("version"),
                "android_model": (report.get("android") or {}).get("model"),
                "reader_name": (report.get("reader_firmware") or {}).get("device_name"),
            }
        )
        return {"status": "stored", "id": report_id}

    @app.post("/api/v1/events", status_code=201, dependencies=[Depends(require_token), Depends(rate_limit)])
    async def receive_events(request: Request):
        body = await request.body()
        if len(body) > config.max_events_per_batch * config.max_event_payload_bytes:
            raise HTTPException(status_code=413, detail="Event batch exceeds the size limit.")
        try:
            batch = json.loads(body)
        except json.JSONDecodeError:
            raise HTTPException(status_code=400, detail="Body is not valid JSON.")
        if not isinstance(batch, dict):
            raise HTTPException(status_code=400, detail="Batch must be a JSON object.")
        install_id = batch.get("install_id")
        if not isinstance(install_id, str) or not 8 <= len(install_id) <= config.max_install_id_length:
            raise HTTPException(status_code=400, detail="Missing or invalid install_id.")
        app_version = batch.get("app_version")
        if not isinstance(app_version, str) or len(app_version) > 32:
            raise HTTPException(status_code=400, detail="Missing or invalid app_version.")
        # Strings bound raw to SQLite must be encodable: a lone surrogate
        # (json.loads accepts it) raises UnicodeEncodeError at the bind.
        for field_value, field_name in ((install_id, "install_id"), (app_version, "app_version")):
            try:
                field_value.encode("utf-8")
            except UnicodeEncodeError:
                raise HTTPException(status_code=400, detail=f"Invalid {field_name}.")
        events = batch.get("events")
        if not isinstance(events, list) or not 1 <= len(events) <= config.max_events_per_batch:
            raise HTTPException(
                status_code=400,
                detail=f"events must be a non-empty list of at most {config.max_events_per_batch} items.",
            )
        for event in events:
            if not isinstance(event, dict):
                raise HTTPException(status_code=400, detail="Each event must be a JSON object.")
            name = event.get("name")
            if not isinstance(name, str) or not 1 <= len(name) <= config.max_event_name_length:
                raise HTTPException(status_code=400, detail="Each event needs a name.")
            try:
                name.encode("utf-8")
            except UnicodeEncodeError:
                raise HTTPException(status_code=400, detail="Invalid event name.")
            ts_ms = event.get("ts_ms")
            if ts_ms is not None and not isinstance(ts_ms, int):
                # A non-int (dict, list, str) would reach the SQLite bind and 500.
                raise HTTPException(status_code=400, detail="ts_ms must be an integer.")
            payload = event.get("payload")
            if payload is not None and (
                not isinstance(payload, dict)
                or len(json.dumps(payload)) > config.max_event_payload_bytes
            ):
                raise HTTPException(status_code=400, detail="Event payload too large.")
        stored = await asyncio.to_thread(
            storage.store_events, install_id, app_version, events, client_ip(request)
        )
        # The SSE feed renders at most a couple hundred items; a full batch
        # (500 events x 2 KB payloads) would queue ~1 MB per subscriber.
        # Publish a capped list plus the true count for the dashboards.
        capped_events = events[:50]
        publish(
            {
                "type": "events",
                "received_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                "stored": stored,
                "events": [
                    {
                        "received_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                        "install_id": install_id,
                        "app_version": app_version,
                        "ts_ms": event.get("ts_ms"),
                        "name": event.get("name"),
                        "payload": event.get("payload") or {},
                    }
                    for event in capped_events
                ],
            }
        )
        return {"status": "stored", "stored": stored}

    # ---- Admin (HTTP Basic) -------------------------------------------------

    def _time_cell(value) -> str:
        """A cell that renders the UTC stamp locally via the page script."""
        text = escape(str(value))
        return f"<time class='ts' datetime='{text}'>{text}</time>"


    _PAGE = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>GBCamera Collector</title>
""" + _FAVICON_LINK + """<style>
""" + _ADMIN_THEME_CSS + """body{margin:2rem}
table{border-collapse:collapse;margin:1rem 0}
td,th{border:1px solid var(--line);padding:.35rem .6rem;text-align:left;font-size:.95rem}
th{color:var(--gb-light)}
tr:hover td{background:var(--card)}
pre{background:var(--card);border:1px solid var(--line);padding:1rem;overflow-x:auto;border-radius:10px}
td pre{max-width:36rem;font-size:.8rem;background:var(--bg);border:none;padding:.2rem}
.pcards{display:flex;flex-wrap:wrap;gap:.75rem;margin:1rem 0}
.pcard{background:var(--card);border:1px solid var(--line);border-left:6px solid var(--dmg);border-radius:10px;padding:.6rem 1rem;min-width:9rem}
.pcard .num{font-size:1.5rem;font-weight:600;color:var(--dmg)}
.pcard .lbl{font-size:.8rem;color:var(--gb-light)}
.pgrid{display:grid;grid-template-columns:repeat(auto-fit,minmax(21rem,1fr));gap:1rem;margin:1rem 0}
.panel{background:var(--card);border:1px solid var(--line);border-left:6px solid var(--dmg);border-radius:10px;padding:.8rem 1rem}
.panel h2{font-size:1rem;margin:.2rem 0 .6rem}
.note{color:var(--hint);font-size:.78rem;margin:.4rem 0 0}
.nodata{color:var(--hint)}
.range{color:var(--gb-light)}
.sbar{display:inline-block;background:var(--line);border-radius:3px;height:.8rem;min-width:8rem;vertical-align:middle}
.sbar span{display:inline-block;background:var(--dmg);height:.8rem;border-radius:3px}
table.settings{margin:.2rem 0 .8rem}
table.settings td,table.settings th{border:none;padding:.15rem .4rem .15rem 0;font-size:.85rem}
table.kv td,table.kv th{border:none;padding:.15rem .4rem .15rem 0;font-size:.9rem}
table.kv th{color:var(--gb-light);white-space:nowrap;vertical-align:top}
.chip{display:inline-block;background:var(--card);border:1px solid var(--line);border-radius:12px;padding:.15rem .7rem;margin-right:.4rem;font-size:.85rem}
.chip.ok{color:var(--dmg);border-color:var(--dmg)}
.chip.warn{color:#f0b45e;border-color:#6e5326}
ul.logs,ul.exceptions{list-style:none;padding:0;max-height:22rem;overflow-y:auto;margin:1rem 0}
ul.logs li,ul.exceptions li{font-family:Consolas,"Cascadia Mono",ui-monospace,monospace;font-size:.78rem;padding:.35rem .6rem;border-radius:4px;margin-bottom:.2rem;white-space:pre-wrap;word-break:break-word}
ul.logs li{background:var(--card);border:1px solid var(--line)}
ul.exceptions li{background:#2d1517;border:1px solid #4a2326;color:#f08c86}
</style>
<script>
// <time class="ts"> cells carry raw UTC ISO stamps; render them in the
// reader's local time zone once the DOM is parsed.
document.addEventListener("DOMContentLoaded", function () {
  document.querySelectorAll("time.ts").forEach(function (node) {
    var parsed = new Date(node.getAttribute("datetime"));
    if (!isNaN(parsed)) node.textContent = parsed.toLocaleString();
  });
});
</script>
</head><body>
<nav><a href="/admin/">Dashboard</a><a href="/admin/live">Live</a><a href="/admin/photos">Photos</a><a href="/admin/reports">Reports</a><a href="/admin/events">Events</a><a href="/admin/installs">Installs</a>
<a href="/admin/export/events">Export events (JSON)</a><a href="/admin/export/database">Export database (SQLite)</a></nav>
""" + _KICKER + """
"""

    # Every admin page ends with the palette picker and its script.
    _PAGE_FOOT = _PAL_PICKER_HTML + _PALETTE_SCRIPT + "</body></html>"

    _LIVE_PAGE = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>GBCamera Collector — Live</title>
""" + _FAVICON_LINK + """<style>
""" + _ADMIN_THEME_CSS + """body{margin:1rem}
nav{margin-bottom:1rem}
h2{font-size:1.05rem;margin:.5rem 0}
.cards{display:flex;flex-wrap:wrap;gap:.75rem;margin:1rem 0}
.card{background:var(--card);border:1px solid var(--line);border-left:6px solid var(--dmg);border-radius:10px;padding:.6rem 1rem;min-width:9rem}
.card .num{font-size:1.5rem;font-weight:600;color:var(--dmg)}
.card .lbl{font-size:.8rem;color:var(--gb-light)}
.cols{display:flex;gap:1.5rem;align-items:flex-start;flex-wrap:wrap}
.col-left{flex:1 1 22rem;min-width:22rem}
.col-right{flex:1 1 26rem;min-width:22rem}
#status{display:inline-block;width:.7rem;height:.7rem;border-radius:50%;background:#d9534f;margin-right:.4rem}
#status.live{background:#28a745}
#feed{list-style:none;margin:0;padding:0}
#feed li{background:var(--card);border:1px solid var(--line);border-left:6px solid var(--dmg);border-radius:10px;padding:.45rem .6rem;margin-bottom:.4rem;font-size:.85rem}
#feed .meta{display:flex;gap:.6rem;align-items:baseline;flex-wrap:wrap}
#feed .t{color:var(--hint);font-family:Consolas,"Cascadia Mono",ui-monospace,monospace}
#feed .name{font-weight:600;font-family:Consolas,"Cascadia Mono",ui-monospace,monospace}
#feed .app{color:var(--gb-light);font-size:.75rem}
#feed details{margin-top:.2rem}
#feed pre{background:var(--bg);border:1px solid var(--line);padding:.4rem;border-radius:6px;font-size:.75rem;overflow-x:auto}
#chart{display:flex;align-items:flex-end;gap:2px;height:6rem;background:var(--card);border:1px solid var(--line);border-radius:10px;padding:.5rem}
#chart .bar{flex:1;background:var(--dmg);border-radius:2px 2px 0 0;min-height:1px;position:relative}
#chart .bar span{position:absolute;bottom:-1.3rem;left:50%;transform:translateX(-50%);font-size:.6rem;color:var(--hint)}
.toprow{display:flex;align-items:center;gap:.5rem;margin:.25rem 0;font-size:.85rem}
.toprow .bar{background:var(--dmg);border-radius:3px;height:1rem;min-width:2px}
.toprow .nm{font-family:Consolas,"Cascadia Mono",ui-monospace,monospace;white-space:nowrap}
.toprow .ct{color:var(--gb-light)}
.toprow{cursor:pointer}
.toprow a{font-size:.75rem;margin-left:.4rem}
#retention-note{color:var(--hint);font-size:.75rem;margin:-.5rem 0 .5rem}
#controls{display:flex;gap:.5rem;align-items:center;margin:.4rem 0;flex-wrap:wrap}
#controls button.paused{background:#f0ad4e;border-color:#eea236;color:#222}
#missed{color:var(--hint);font-size:.8rem}
</style></head><body>
<nav><a href="/admin/">Dashboard</a><a href="/admin/live">Live</a><a href="/admin/photos">Photos</a><a href="/admin/reports">Reports</a><a href="/admin/events">Events</a><a href="/admin/installs">Installs</a>
<a href="/admin/export/events">Export events (JSON)</a><a href="/admin/export/database">Export database (SQLite)</a></nav>
""" + _KICKER + """
<h1>Live telemetry <span id="status"></span><small id="conn" style="font-size:.8rem;color:var(--hint)"></small></h1>
<div class="cards">
<div class="card"><div class="num" id="c-total">–</div><div class="lbl">Events (total)</div></div>
<div class="card"><div class="num" id="c-24h">–</div><div class="lbl">Events (24 h)</div></div>
<div class="card"><div class="num" id="c-7d">–</div><div class="lbl">Events (7 days)</div></div>
<div class="card"><div class="num" id="c-installs">–</div><div class="lbl">Installs</div></div>
<div class="card"><div class="num" id="c-reports">–</div><div class="lbl">Reports</div></div>
</div>
<div id="retention-note"></div>
<div class="cols">
<div class="col-left">
<h2>Events per hour (UTC, last 24 h)</h2>
<select id="hourly-name"><option value="">(all events)</option></select>
<div id="chart"></div>
<div style="height:1.4rem"></div>
<h2>Top events (7 days)</h2>
<div id="top"></div>
</div>
<div class="col-right">
<h2>Live feed</h2>
<div id="controls">
<button id="pause">Pause</button>
<span id="missed"></span>
<input id="filter" type="text" placeholder="Filter by event name…" size="22">
</div>
<ul id="feed"></ul>
</div>
</div>
<script>
const FEED_MAX = 200;
let paused = false;
let missed = 0;
function el(tag, cls, text) {
  const node = document.createElement(tag);
  if (cls) node.className = cls;
  if (text !== undefined) node.textContent = text;
  return node;
}
function fmtTime(iso) {
  const d = new Date(iso);
  return isNaN(d) ? iso : d.toLocaleTimeString();
}
function setCard(id, value) { document.getElementById(id).textContent = value; }
function eventFilter() {
  return document.getElementById("filter").value.trim().toLowerCase();
}
function renderChart(hours) {
  const chart = document.getElementById("chart");
  chart.textContent = "";
  const maxHour = Math.max(1, ...hours.map(h => h.total));
  hours.forEach((h, i) => {
    const bar = el("div", "bar");
    bar.style.height = Math.round(100 * h.total / maxHour) + "%";
    bar.title = h.hour + " — " + h.total + " events";
    if (i % 6 === 0) bar.appendChild(el("span", null, h.hour.slice(11)));
    chart.appendChild(bar);
  });
}
async function loadHourly() {
  const name = document.getElementById("hourly-name").value;
  try {
    const url = name ? "/admin/api/hourly?name=" + encodeURIComponent(name) : "/admin/api/hourly";
    const data = await (await fetch(url)).json();
    renderChart(data.per_hour);
  } catch (e) { /* next poll will retry */ }
}
function renderSummary(s) {
  setCard("c-total", s.events_total);
  setCard("c-24h", s.events_24h);
  setCard("c-7d", s.events_7d);
  setCard("c-installs", s.installs);
  setCard("c-reports", s.reports_total);
  const select = document.getElementById("hourly-name");
  const current = select.value;
  const known = new Set(Array.from(select.options).map(o => o.value));
  (s.top_events || []).forEach(r => {
    if (!known.has(r.event_name)) {
      select.appendChild(el("option", null, r.event_name)).value = r.event_name;
    }
  });
  select.value = current;
  const top = document.getElementById("top");
  top.textContent = "";
  const rows = s.top_events || [];
  const maxTop = rows.length ? rows[0].total : 1;
  rows.forEach(r => {
    const row = el("div", "toprow");
    row.title = "Click to filter the hourly chart on this event";
    row.addEventListener("click", () => {
      select.value = r.event_name;
      loadHourly();
    });
    row.appendChild(el("span", "nm", r.event_name));
    const bar = el("span", "bar");
    bar.style.width = Math.round(220 * r.total / maxTop) + "px";
    row.appendChild(bar);
    row.appendChild(el("span", "ct", r.total));
    const link = el("a", null, "list");
    link.href = "/admin/events?name=" + encodeURIComponent(r.event_name);
    link.title = "Open the filtered events page";
    row.appendChild(link);
    top.appendChild(row);
  });
  if (!rows.length) top.appendChild(el("p", null, "No events yet."));
  const note = [];
  if (s.events_retention_days) note.push("events kept " + s.events_retention_days + " days");
  if (s.report_retention_days) note.push("reports kept " + s.report_retention_days + " days");
  document.getElementById("retention-note").textContent = note.join(" — ");
}
async function loadSummary() {
  try { renderSummary(await (await fetch("/admin/api/summary")).json()); }
  catch (e) { /* next poll will retry */ }
}
function feedItem(evt) {
  const li = el("li");
  const meta = el("div", "meta");
  meta.appendChild(el("span", "t", fmtTime(evt.received_at)));
  const name = el("span", "name", evt.type === "report"
    ? "report_uploaded" : (evt.name || evt.event_name || "?"));
  name.style.color = evt.type === "report" ? "#b36b00" : "";
  meta.appendChild(name);
  if (evt.install_id) meta.appendChild(el("span", "app", evt.install_id.slice(0, 8) + "…"));
  if (evt.app_version) meta.appendChild(el("span", "app", "v" + evt.app_version));
  li.appendChild(meta);
  const payload = evt.type === "report" ? {id: evt.id, android_model: evt.android_model, reader_name: evt.reader_name} : evt.payload;
  if (payload && Object.keys(payload).length) {
    const details = el("details");
    details.appendChild(el("summary", null, "payload"));
    const pre = el("pre");
    pre.textContent = JSON.stringify(payload, null, 2);
    details.appendChild(pre);
    li.appendChild(details);
  }
  return li;
}
function itemMatches(evt) {
  const filter = eventFilter();
  if (!filter) return true;
  const name = evt.type === "report" ? "report_uploaded" : (evt.name || evt.event_name || "");
  return name.toLowerCase().includes(filter);
}
function updateMissed() {
  document.getElementById("missed").textContent = missed ? missed + " new while paused" : "";
}
function prepend(item) {
  const feed = document.getElementById("feed");
  feed.insertBefore(item, feed.firstChild);
  while (feed.children.length > FEED_MAX) feed.removeChild(feed.lastChild);
}
async function loadRecent() {
  try {
    const data = await (await fetch("/admin/api/events?limit=50")).json();
    data.events.slice().reverse().forEach(e => { if (itemMatches(e)) prepend(feedItem(e)); });
  } catch (e) { /* ignore */ }
}
function setStatus(live, label) {
  document.getElementById("status").className = live ? "live" : "";
  document.getElementById("conn").textContent = label;
}
function connectStream() {
  const source = new EventSource("/admin/api/stream");
  source.onopen = () => {
    setStatus(true, "live");
    // A redeploy (or any outage) drops the stream: the browser retries on
    // its own, but events published while offline were missed — re-sync
    // the counters and chart from the server on every (re)connection.
    loadSummary();
    loadHourly();
  };
  source.onerror = () => setStatus(false, "reconnecting…");
  source.onmessage = (msg) => {
    let data;
    try { data = JSON.parse(msg.data); } catch (e) { return; }
    if (data.type === "events") {
      const events = data.events || [];
      // The published list is capped for SSE; "stored" carries the true count.
      const count = data.stored || events.length;
      events.forEach(e => { e.received_at = e.received_at || data.received_at; });
      if (paused) { missed += count; updateMissed(); }
      else events.forEach(e => { if (itemMatches(e)) prepend(feedItem(e)); });
      const total = document.getElementById("c-total");
      const h24 = document.getElementById("c-24h");
      if (total.textContent !== "–") total.textContent = (+total.textContent || 0) + count;
      if (h24.textContent !== "–") h24.textContent = (+h24.textContent || 0) + count;
    } else if (data.type === "report") {
      data.received_at = data.received_at || new Date().toISOString();
      if (paused) { missed += 1; updateMissed(); }
      else if (itemMatches(data)) prepend(feedItem(data));
      const rep = document.getElementById("c-reports");
      if (rep.textContent !== "–") rep.textContent = (+rep.textContent || 0) + 1;
    }
  };
}
document.getElementById("pause").addEventListener("click", () => {
  paused = !paused;
  const button = document.getElementById("pause");
  button.textContent = paused ? "Resume" : "Pause";
  button.className = paused ? "paused" : "";
  if (!paused && missed) {
    loadRecent();
    missed = 0;
    updateMissed();
  }
});
document.getElementById("hourly-name").addEventListener("change", loadHourly);
loadSummary();
loadHourly();
loadRecent();
connectStream();
setInterval(loadSummary, 15000);
</script>
""" + _PAL_PICKER_HTML + _PALETTE_SCRIPT + """</body></html>
"""

    @app.get("/admin/", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_dashboard():
        reports_total = storage.count_reports()
        events_total = storage.count_events()
        events_week = storage.count_events(since_days=7)
        events_day = storage.count_events(since_days=1)
        installs = storage.count_installs()
        photos_total = len(storage.list_events(name="photo_captured", limit=1000))
        top_events = storage.top_event_names()

        def card(value, label, href=None):
            number = f"<div class='num'>{value}</div>"
            if href:
                number = f"<a href='{href}' style='text-decoration:none;color:inherit'>{number}</a>"
            return f"<div class='pcard'>{number}<div class='lbl'>{label}</div></div>"

        # Sparkline of the last 7 days (168 UTC hours, gaps at zero).
        per_hour = storage.events_per_hour(168)
        totals = [row["total"] for row in per_hour]
        width, height = 720, 80
        max_total = max(totals) if totals else 0
        points = []
        for i, total in enumerate(totals):
            x = round(width * i / max(1, len(totals) - 1), 1)
            y = height - (round((height - 6) * total / max_total) if max_total else 0)
            points.append(f"{x},{y}")
        spark = (
            "<svg viewBox='0 0 " + str(width) + " " + str(height) + "' width='100%' role='img'>"
            + "<polyline fill='none' style='stroke:var(--dmg)' stroke-width='2' "
            f"points='{' '.join(points)}'/>"
            + f"<text x='0' y='{height - 2}' font-size='10' fill='#888'>7 days ago</text>"
            + f"<text x='{width}' y='{height - 2}' font-size='10' fill='#888' text-anchor='end'>now</text>"
            + "</svg>"
        )

        rows = "".join(
            "<tr>"
            f"<td><a href='/admin/events?name={quote(str(row['event_name']))}'>"
            f"{escape(str(row['event_name']))}</a></td><td>{row['total']}</td></tr>"
            for row in top_events
        )
        return HTMLResponse(
            _PAGE
            + "<h1>" + _logo_mark(24) + "GBCamera Collector</h1>"
            + "<div class='pcards'>"
            + card(reports_total, "Reports", "/admin/reports")
            + card(events_total, "Events (total)", "/admin/events")
            + card(events_week, "Events (7 days)", "/admin/events")
            + card(events_day, "Events (24 h)", "/admin/events")
            + card(photos_total, "Photos captured", "/admin/photos")
            + card(installs, "Distinct installs", "/admin/installs")
            + "</div>"
            + "<div class='panel'><h2>Activity — last 7 days (events per hour, UTC)</h2>"
            + spark
            + "</div>"
            + "<h2>Top events (7 days)</h2>"
            + (f"<table><tr><th>Event</th><th>Count</th></tr>{rows}</table>" if rows else "<p>No events yet.</p>")
            + "<p>Real-time metrics live on the <a href='/admin/live'>Live dashboard</a>, "
              "photo image analysis on the <a href='/admin/photos'>Photo analysis</a> page.</p>"
            + _PAGE_FOOT
        )

    @app.get("/admin/reports", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_reports():
        reports = storage.list_reports()
        rows = "".join(
            "<tr>"
            f"<td>{row['id']}</td><td>{_time_cell(row['received_at'])}</td>"
            f"<td>{escape(str(row['app_version']))}</td>"
            f"<td>{escape(str(row['android_model'] or ''))}</td>"
            f"<td>{escape(str(row['reader_name'] or ''))}</td>"
            f"<td><code title='{escape(str(row['install_id'] or ''))}'>"
            f"{escape((row['install_id'] or '')[:8])}</code></td>"
            f"<td><a href='/admin/reports/{row['id']}'>view</a> "
            f"<a href='/admin/reports/{row['id']}/download'>download</a></td>"
            "</tr>"
            for row in reports
        )
        return HTMLResponse(
            _PAGE
            + "<h1>Diagnostic reports</h1>"
            + (f"<table><tr><th>#</th><th>Received</th><th>App</th><th>Android</th>"
               f"<th>Reader</th><th>Install</th><th></th></tr>{rows}</table>"
               if rows
               else "<p>No reports yet.</p>")
            + _PAGE_FOOT
        )

    def _kv_rows(section: dict) -> str:
        return "".join(
            f"<tr><th>{escape(str(key))}</th><td>{escape(str(value))}</td></tr>"
            for key, value in section.items()
            if value is not None
        )

    def _log_block(title: str, entries, css_class: str = "logs") -> str:
        if not entries:
            return ""
        items = "".join(f"<li>{escape(str(entry))}</li>" for entry in entries)
        return f"<h2>{escape(title)}</h2><ul class='{css_class}'>{items}</ul>"

    def _render_report_body(report: dict) -> str:
        application = report.get("application") or {}
        android = report.get("android") or {}
        connection = report.get("connection") or {}
        firmware = report.get("reader_firmware") or {}
        reader = report.get("usb_reader") or {}
        cartridge = report.get("cartridge") or {}
        install_id = report.get("install_id")

        def chip(label: str, value) -> str:
            state = "ok" if str(value) in ("connected", "active", "ready") else "warn"
            return (f"<span class='chip {state}'><b>{escape(label)}</b> "
                    f"{escape(str(value))}</span>")

        parts = ["<div class='pcards'>"]
        for value, label in (
            (application.get("version"), "App version"),
            (f"{android.get('manufacturer', '?')} {android.get('model', '?')}", "Device"),
            (android.get("api_level"), "API level"),
            (firmware.get("device_name") or reader.get("product"), "Reader"),
            (cartridge.get("title"), "Cartridge"),
            (install_id[:8] if install_id else None, "Install"),
        ):
            if value is not None and value != "? ?":
                parts.append(f"<div class='pcard'><div class='num'>{escape(str(value))}"
                             f"</div><div class='lbl'>{escape(label)}</div></div>")
        parts.append("</div>")

        chips = "".join(filter(None, (
            chip("USB", connection.get("usb_status", "unknown")),
            chip("Serial", connection.get("serial_status", "unknown")),
            chip("Camera", connection.get("camera_status", "unknown")),
            f"<span class='chip'><b>Stage</b> {escape(str(connection.get('camera_stage', 'unknown')))}</span>"
            if connection.get("camera_stage") else "",
        )))
        parts.append(f"<p>{chips}</p>")

        for title, section in (
            ("Reader firmware", firmware),
            ("USB reader", reader),
        ):
            rows = _kv_rows(section)
            if rows:
                parts.append(f"<h2>{title}</h2><table class='kv'>{rows}</table>")

        # Per-lens sensor bounds (since app 1.9.1): the clamps that make
        # ratio estimates read low on narrow-ceiling devices.
        capabilities = report.get("camera_capabilities") or []
        if capabilities:
            cap_rows = "".join(
                "<tr>"
                f"<th>{escape(str(cap.get('lens')))}</th>"
                f"<td>{cap.get('exposure_min_us') if cap.get('exposure_min_us') is not None else '–'}"
                f" – {cap.get('exposure_max_us') if cap.get('exposure_max_us') is not None else '–'} µs"
                f" · orientation {escape(str(cap.get('sensor_orientation')))}</td>"
                "</tr>"
                for cap in capabilities
                if cap.get("lens") is not None
            )
            if cap_rows:
                parts.append(
                    "<h2>Camera capabilities</h2>"
                    "<table class='kv'><tr><th>Lens</th><th>Exposure range</th></tr>"
                    + cap_rows + "</table>"
                )

        frames = report.get("camera_frames") or []
        if frames:
            frame_rows = "".join(
                "<tr>"
                f"<td>{frame.get('capture_number')}</td>"
                f"<td><span class='chip {'ok' if frame.get('complete') else 'warn'}'>"
                f"{'complete' if frame.get('complete') else 'partial'}</span></td>"
                f"<td>{frame.get('received_bytes')}/{frame.get('expected_bytes')}</td>"
                f"<td><code>{escape(str(frame.get('crc32', '')))}</code></td>"
                f"<td>{frame.get('exposure_microseconds')} µs</td>"
                "</tr>"
                for frame in frames
            )
            parts.append(
                "<h2>Camera frames</h2><table><tr><th>#</th><th>State</th>"
                f"<th>Bytes</th><th>CRC32</th><th>Exposure</th></tr>{frame_rows}</table>"
            )

        parts.append(_log_block("Relevant exceptions", report.get("relevant_exceptions"), "exceptions"))
        parts.append(_log_block("Crash history (previous restarts)", report.get("crash_history"), "exceptions"))
        parts.append(_log_block("Application logs", report.get("application_logs"), "logs"))
        return "".join(parts)

    @app.get("/admin/reports/{report_id}", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_report_view(report_id: int):
        file_path = storage.get_report_file(report_id)
        if file_path is None or not os.path.isfile(file_path):
            raise HTTPException(status_code=404, detail="Report not found.")
        with open(file_path, encoding="utf-8") as handle:
            report_json = handle.read()
        try:
            report = json.loads(report_json)
            body = _render_report_body(report)
        except json.JSONDecodeError:
            # A truncated or corrupted report file must not 500 the admin:
            # show the raw content with a warning instead.
            body = (
                "<p><strong>Warning: this report file is not valid JSON "
                "(possibly truncated); showing the raw content.</strong></p>"
                f"<pre>{escape(report_json)}</pre>"
            )
        return HTMLResponse(
            _PAGE
            + f"<h1>Report #{report_id}</h1>"
            + f"<p><a href='/admin/reports/{report_id}/download'>Download raw JSON</a></p>"
            + body
            + _PAGE_FOOT
        )

    @app.get("/admin/reports/{report_id}/download", dependencies=[Depends(require_admin)])
    def admin_report_download(report_id: int):
        file_path = storage.get_report_file(report_id)
        if file_path is None or not os.path.isfile(file_path):
            raise HTTPException(status_code=404, detail="Report not found.")
        return FileResponse(
            file_path,
            media_type="application/json",
            filename=f"gbcamera-diagnostic-report-{report_id}.json",
        )

    @app.get("/admin/events", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_events(name: str | None = None, install: str | None = None):
        events = storage.list_events(name=name, install_id=install)
        filter_hint = escape(name) if name else ""
        install_hint = escape(install) if install else ""
        # Device model per install, from the diagnostic reports — lets you
        # follow one Discord user's install across its events.
        models = storage.install_models() if events else {}
        rows = ""
        for event in events:
            # Full payload, pretty-printed on demand: the truncated 200-char
            # slice made the image-analysis values (vals, mean, bands…)
            # unreadable for debugging.
            try:
                payload_text = json.dumps(json.loads(event["payload"]), indent=2)
            except (TypeError, json.JSONDecodeError):
                payload_text = str(event["payload"])
            short_install = str(event["install_id"])[:8]
            model = models.get(event["install_id"])
            rows += (
                "<tr>"
                f"<td>{_time_cell(event['received_at'])}</td>"
                f"<td><a href='/admin/events?install={escape(str(event['install_id']))}' "
                f"title='{escape(str(event['install_id']))}'>{escape(short_install)}…</a>"
                + (f"<br><small>{escape(str(model))}</small>" if model else "")
                + "</td>"
                f"<td>{escape(str(event['app_version']))}</td>"
                f"<td>{escape(str(event['event_name']))}</td>"
                f"<td><details><summary>payload</summary><pre>{escape(payload_text)}</pre></details></td>"
                "</tr>"
            )
        shown_note = (
            f"<p>Showing the latest {len(events)} events.</p>"
            if events else ""
        )
        # The ?name= and ?install= filters work server-side; expose them.
        filter_form = (
            "<form method='get' action='/admin/events' style='margin:.4rem 0 1rem'>"
            f"<input type='text' name='name' value='{filter_hint}' placeholder='Event name…' size='18'> "
            f"<input type='text' name='install' value='{install_hint}' placeholder='Install ID…' size='24'> "
            "<button type='submit'>Filter</button> "
            "</form>"
        )
        active_filters = []
        if filter_hint:
            active_filters.append(f"<code>{filter_hint}</code>")
        if install_hint:
            active_filters.append(f"<code>{install_hint}</code>")
        if active_filters:
            filter_form += ("<p>Filtered on " + " + ".join(active_filters)
                            + " — <a href='/admin/events'>clear</a></p>")
        return HTMLResponse(
            _PAGE
            + f"<h1>Events{(' — ' + filter_hint) if filter_hint else ''}</h1>"
            + filter_form
            + shown_note
            + (f"<table><tr><th>Received</th><th>Install</th><th>App</th><th>Event</th><th>Payload</th></tr>{rows}</table>"
               if rows
               else "<p>No events yet.</p>")
            + _PAGE_FOOT
        )

    # ---- Live dashboard (real-time reading of the metrics) -----------------

    @app.get("/admin/api/summary", dependencies=[Depends(require_admin)])
    def admin_api_summary():
        return {
            "events_total": storage.count_events(),
            "events_7d": storage.count_events(since_days=7),
            "events_24h": storage.count_events(since_days=1),
            "installs": storage.count_installs(),
            "reports_total": storage.count_reports(),
            "top_events": storage.top_event_names(),
            "per_hour": storage.events_per_hour(24),
            "events_retention_days": config.events_retention_days,
            "report_retention_days": config.report_retention_days,
        }

    @app.get("/admin/api/events", dependencies=[Depends(require_admin)])
    def admin_api_events(limit: int = 100):
        limit = max(1, min(limit, 500))
        events = storage.list_events(limit=limit)
        for event in events:
            try:
                event["payload"] = json.loads(event["payload"])
            except (TypeError, json.JSONDecodeError):
                pass
        return {"events": events}

    @app.get("/admin/api/stream", dependencies=[Depends(require_admin)])
    async def admin_api_stream():
        queue: asyncio.Queue = asyncio.Queue()
        subscribers.add(queue)

        async def stream():
            try:
                yield "retry: 5000\n\n"
                yield ": connected\n\n"
                while True:
                    try:
                        message = await asyncio.wait_for(queue.get(), timeout=20.0)
                    except asyncio.TimeoutError:
                        # Heartbeat: keeps proxies (Cloudflare Tunnel) from
                        # closing the idle connection.
                        yield ": ping\n\n"
                        continue
                    yield "data: " + json.dumps(message, ensure_ascii=False) + "\n\n"
            finally:
                subscribers.discard(queue)

        return StreamingResponse(
            stream(),
            media_type="text/event-stream",
            headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
        )

    @app.get("/admin/api/hourly", dependencies=[Depends(require_admin)])
    def admin_api_hourly(name: str | None = None):
        return {"per_hour": storage.events_per_hour(24, name=name)}

    # ---- Photo analysis dashboard data ------------------------------------

    def _histogram(values: list, bucket_count: int, lo: float, hi: float) -> list:
        buckets = [0] * bucket_count
        span = (hi - lo) / bucket_count or 1.0
        for value in values:
            index = int((value - lo) / span)
            if 0 <= index < bucket_count:
                buckets[index] += 1
        return buckets

    def _percentile(sorted_values: list, fraction: float):
        if not sorted_values:
            return None
        index = min(len(sorted_values) - 1, int(round(fraction * (len(sorted_values) - 1))))
        return sorted_values[index]

    def _photo_stats(limit: int) -> dict:
        """Aggregate the image-analysis payloads of photo_captured events so
        the photo dashboard can show distributions, not one photo at a time."""
        events = storage.list_events(name="photo_captured", limit=max(1, min(limit, 1000)))
        means, stds, entropies, brights, darks = [], [], [], [], []
        torch_means: dict[str, list] = {"on": [], "off": []}
        torch_stds: dict[str, list] = {"on": [], "off": []}
        bands_sums, vals_sums = [], []
        sources, modes, palettes, contrasts, gains, exposures = {}, {}, {}, {}, {}, {}
        effects, effect_strengths = {}, {}
        phone_exposures, torch_states = {}, {}
        sensor_ratios: dict[str, list] = {}
        # install_id -> lens ("back"/"front"/"unknown") -> ratio samples;
        # the assumed ratio differs per lens (8.0 back vs 4.0 front), so
        # estimates must not mix them. "clamped" counts samples pinned at
        # the app's 250 ms phone-exposure ceiling, whose ratio underestimates.
        sensor_ratios_by_lens: dict[str, dict] = {}
        timestamps = []
        without_image = 0
        image_reasons = {}
        for event in events:
            try:
                payload = json.loads(event["payload"])
                image = payload.get("image") or {}
            except (TypeError, json.JSONDecodeError):
                continue
            mean, std, entropy = image.get("mean"), image.get("std"), image.get("entropy")
            if mean is None or std is None:
                # photo_captured without a usable frame analysis (no frame
                # received, wrong frame size, or pre-analysis app version).
                without_image += 1
                reason = payload.get("image_reason") or image.get("reason")
                if reason:
                    image_reasons[str(reason)] = image_reasons.get(str(reason), 0) + 1
                continue
            means.append(mean)
            stds.append(std)
            # Torch-lit shots are a different population: a photo taken
            # with the lamp on never reads like one taken in the dark.
            if payload.get("torch") is not None:
                torch_key = "on" if payload["torch"] else "off"
                torch_means[torch_key].append(mean)
                torch_stds[torch_key].append(std)
            if entropy is not None:
                entropies.append(entropy)
            if image.get("tiles_bright") is not None:
                brights.append(image["tiles_bright"])
            if image.get("tiles_dark") is not None:
                darks.append(image["tiles_dark"])
            if isinstance(image.get("bands"), list) and image["bands"]:
                if not bands_sums:
                    bands_sums = [0.0] * len(image["bands"])
                if len(image["bands"]) == len(bands_sums):
                    for i, band in enumerate(image["bands"]):
                        bands_sums[i] += band
            if isinstance(image.get("vals"), list) and image["vals"]:
                if not vals_sums:
                    vals_sums = [0.0] * len(image["vals"])
                if len(image["vals"]) == len(vals_sums):
                    for i, val in enumerate(image["vals"]):
                        vals_sums[i] += val
            for counter, key in (
                (sources, payload.get("source")),
                (modes, payload.get("mode")),
                (palettes, payload.get("palette")),
            ):
                if key is not None:
                    counter[key] = counter.get(key, 0) + 1
            if payload.get("contrast_level") is not None:
                contrasts[str(payload["contrast_level"])] = contrasts.get(str(payload["contrast_level"]), 0) + 1
            if payload.get("effect_mode") is not None:
                effects[str(payload["effect_mode"])] = effects.get(str(payload["effect_mode"]), 0) + 1
            if payload.get("effect_strength") is not None:
                key = str(payload["effect_strength"])
                effect_strengths[key] = effect_strengths.get(key, 0) + 1
            if payload.get("gain_index") is not None:
                gains[str(payload["gain_index"])] = gains.get(str(payload["gain_index"]), 0) + 1
            if payload.get("exposure_us") is not None:
                exposures[str(payload["exposure_us"])] = exposures.get(str(payload["exposure_us"]), 0) + 1
            if payload.get("phone_exposure_us") is not None:
                phone_exposures[str(payload["phone_exposure_us"])] = \
                    phone_exposures.get(str(payload["phone_exposure_us"]), 0) + 1
            # Sensor sensitivity ratio the phone ended up applying:
            # GB exposure requested / phone exposure actually integrated.
            # phone_exposure_us == 0 means the auto-exposure fallback was
            # in place, so no ratio can be derived from that shot.
            exposure = payload.get("exposure_us")
            phone_exposure = payload.get("phone_exposure_us")
            if exposure and phone_exposure and event.get("install_id"):
                ratio = round(exposure / phone_exposure, 3)
                sensor_ratios.setdefault(event["install_id"], []).append(ratio)
                lens_key = payload.get("lens") if payload.get("lens") in ("back", "front") else "unknown"
                group = (sensor_ratios_by_lens
                         .setdefault(event["install_id"], {})
                         .setdefault(lens_key, {"ratios": [], "clamped": 0}))
                group["ratios"].append(ratio)
                if phone_exposure >= 250000:
                    group["clamped"] += 1
            if payload.get("torch") is not None:
                torch_states["on" if payload["torch"] else "off"] = \
                    torch_states.get("on" if payload["torch"] else "off", 0) + 1
            timestamps.append(event["received_at"])

        def stats(values, bucket_count, lo, hi):
            if not values:
                return {"count": 0, "avg": None, "p5": None, "p50": None,
                        "p95": None, "hist": []}
            ordered = sorted(values)
            return {
                "count": len(values),
                "avg": round(sum(values) / len(values), 2),
                "p5": _percentile(ordered, 0.05),
                "p50": _percentile(ordered, 0.5),
                "p95": _percentile(ordered, 0.95),
                "hist": _histogram(values, bucket_count, lo, hi),
            }

        photo_count = len(means)
        return {
            "count": photo_count,
            "without_image": without_image,
            "image_reasons": image_reasons,
            "first": min(timestamps) if timestamps else None,
            "last": max(timestamps) if timestamps else None,
            "sources": sources,
            "modes": modes,
            "palettes": palettes,
            "contrast_levels": contrasts,
            "gain_indexes": gains,
            "effect_modes": effects,
            "effect_strengths": effect_strengths,
            "exposure_us": exposures,
            "phone_exposure_us": phone_exposures,
            "torch": torch_states,
            "sensor_ratios": sensor_ratios,
            "sensor_ratios_by_lens": sensor_ratios_by_lens,
            "mean": stats(means, 16, 0, 255),
            "std": stats(stds, 16, 0, 255),
            "mean_by_torch": {key: stats(values, 16, 0, 255)
                              for key, values in torch_means.items()},
            "std_by_torch": {key: stats(values, 16, 0, 255)
                             for key, values in torch_stds.items()},
            "entropy": stats(entropies, 10, 0, 2),
            "tiles_bright": stats(brights, 14, 0, 224),
            "tiles_dark": stats(darks, 14, 0, 224),
            "bands_avg": [round(s / photo_count, 1) for s in bands_sums] if bands_sums and photo_count else [],
            "vals_avg_pct": [
                round(100 * s / sum(vals_sums), 1) for s in vals_sums
            ] if vals_sums and photo_count else [],
        }

    @app.get("/admin/api/photos", dependencies=[Depends(require_admin)])
    def admin_api_photos(limit: int = 500):
        return _photo_stats(limit)

    # ---- Photo analysis page (server-rendered SVG charts) ---------------

    def _svg_histogram(hist, lo_label: str, hi_label: str, unit: str = "") -> str:
        if not hist or not any(hist):
            return "<p class='nodata'>No data yet.</p>"
        width, height, top = 340, 132, 16
        bucket_count = len(hist)
        bucket_width = (width - 2) / bucket_count
        max_value = max(hist)
        parts = []
        for i, value in enumerate(hist):
            bar_height = round((height - top) * value / max_value)
            x = 1 + i * bucket_width
            y = height - bar_height
            parts.append(
                f"<rect x='{x:.1f}' y='{y}' width='{bucket_width - 1:.1f}' "
                f"height='{bar_height}' style='fill:var(--dmg)' rx='1'/>"
            )
            if value:
                parts.append(
                    f"<text x='{x + bucket_width / 2:.0f}' y='{y - 3}' font-size='9' "
                    f"text-anchor='middle' fill='#888'>{value}</text>"
                )
        parts.append(f"<text x='1' y='{height + 11}' font-size='9' fill='#888'>{lo_label}</text>")
        parts.append(f"<text x='{width}' y='{height + 11}' font-size='9' fill='#888' text-anchor='end'>{hi_label}{unit}</text>")
        return (
            f"<svg viewBox='0 0 {width} {height + 14}' width='100%' role='img'>"
            + "".join(parts) + "</svg>"
        )

    def _svg_bands(bands: list) -> str:
        if not bands:
            return "<p class='nodata'>No data yet.</p>"
        row_height, gap, label_w, chart_w = 22, 5, 44, 250
        width = label_w + chart_w + 46
        height = len(bands) * (row_height + gap)
        parts = []
        for i, band in enumerate(bands):
            bar_width = round(chart_w * band / 255)
            y = i * (row_height + gap)
            parts.append(
                f"<text x='{label_w - 8}' y='{y + row_height - 7}' font-size='10' "
                f"text-anchor='end' fill='#888'>band {i}</text>"
                f"<rect x='{label_w}' y='{y}' width='{chart_w}' height='{row_height}' style='fill:var(--line)' rx='2'/>"
                f"<rect x='{label_w}' y='{y}' width='{bar_width}' height='{row_height}' style='fill:var(--dmg)' rx='2'/>"
                f"<text x='{label_w + chart_w + 6}' y='{y + row_height - 7}' font-size='10' fill='#888'>{band}</text>"
            )
        return (
            f"<svg viewBox='0 0 {width} {height}' width='100%' role='img'>"
            + "".join(parts) + "</svg>"
        )

    def _svg_vals_mix(vals_pct: list) -> str:
        if not vals_pct:
            return "<p class='nodata'>No data yet.</p>"
        # The four Game Boy sensor values, rendered with the active tones.
        tones = ("var(--gb-black)", "var(--gb-dark)", "var(--gb-light)", "var(--gb-white)")
        width, height = 340, 34
        parts, x = [], 0
        for i, pct in enumerate(vals_pct):
            segment = round(width * pct / 100)
            parts.append(
                f"<rect x='{x}' y='6' width='{max(segment, 1)}' height='22' style='fill:{tones[i % 4]}'/>"
            )
            if pct >= 6:
                parts.append(
                    f"<text x='{x + segment / 2:.0f}' y='21' font-size='10' "
                    f"text-anchor='middle' style='fill:{tones[3 - i % 4]}'>{pct}%</text>"
                )
            x += segment
        parts.append(
            f"<text x='0' y='{height - 1}' font-size='9' fill='#888'>value 0 (darkest)</text>"
            f"<text x='{width}' y='{height - 1}' font-size='9' fill='#888' text-anchor='end'>value 3 (brightest)</text>"
        )
        return f"<svg viewBox='0 0 {width} {height}' width='100%' role='img'>" + "".join(parts) + "</svg>"

    def _settings_rows(counter: dict, total: int, label: str) -> str:
        if not counter:
            return ""
        rows = [
            f"<tr><th>{escape(label)}</th><th>Share</th></tr>"
        ]
        for key, count in sorted(counter.items(), key=lambda item: -item[1])[:8]:
            pct = round(100 * count / total) if total else 0
            bar = (
                f"<span class='sbar'><span style='width:{pct}%'></span></span> {count}"
            )
            rows.append(f"<tr><td><code>{escape(str(key))}</code></td><td>{bar}</td></tr>")
        return "<table class='settings'>" + "".join(rows) + "</table>"

    def _sensor_ratio_panel(data: dict) -> str:
        """Per-device-model sensor sensitivity ratio estimates, correlated
        from photo events (install_id + exposures + lens) with diagnostic
        reports (install_id + android_model). Shown once a model has enough
        photos for the estimate to mean something."""
        ratios_by_install = data.get("sensor_ratios_by_lens") or {}
        if not ratios_by_install:
            return ""
        models = storage.install_models()
        # (model, lens) -> merged ratio samples + installs + clamped count.
        groups: dict[tuple[str, str], dict] = {}
        for install_id, lenses in ratios_by_install.items():
            model = models.get(install_id) or "Unknown device"
            for lens_key, group in lenses.items():
                key = (model, lens_key)
                bucket = groups.setdefault(key, {"ratios": [], "installs": set(), "clamped": 0})
                bucket["ratios"].extend(group["ratios"])
                bucket["installs"].add(install_id)
                bucket["clamped"] += group.get("clamped", 0)
        rows = []
        for (model, lens_key), bucket in sorted(groups.items()):
            ratios = bucket["ratios"]
            if len(ratios) < 5:
                continue
            ordered = sorted(ratios)
            median = ordered[len(ordered) // 2] if len(ordered) % 2 else \
                round((ordered[len(ordered) // 2 - 1] + ordered[len(ordered) // 2]) / 2, 2)
            clamped_note = (f" ({bucket['clamped']} at the 250 ms ceiling)"
                            if bucket["clamped"] else "")
            lens_label = {"back": " — back camera", "front": " — selfie"}.get(lens_key, "")
            install_links = ", ".join(
                f"<a href='/admin/events?install={escape(str(install))}'>"
                f"{escape(str(install)[:8])}…</a>"
                for install in sorted(bucket["installs"])
            )
            rows.append(
                "<tr>"
                f"<td>{escape(str(model))}{lens_label}</td>"
                f"<td>{install_links}</td>"
                f"<td>{len(ratios)}</td>"
                f"<td><b>{median}</b></td>"
                f"<td>{round(sum(ratios) / len(ratios), 2)}</td>"
                f"<td>{ordered[0]} – {ordered[-1]}{clamped_note}</td>"
                "</tr>"
            )
        if not rows:
            return ""
        return (
            "<div class='panel'><h2>Sensor ratio estimates</h2>"
            "<table><tr><th>Device model</th><th>Installs</th><th>Photos</th>"
            "<th>Median ratio</th><th>Average</th><th>Range</th></tr>"
            + "".join(rows) + "</table>"
            "<p class='note'>Ratio = Game Boy exposure requested ÷ phone "
            "exposure actually integrated, per photo and lens. The app "
            "assumes 8.0 (back camera) or 4.0 (selfie); a median below the "
            "assumed value means the phone clamped its exposure ceiling and "
            "the shot ran darker than the Game Boy setting — samples pinned "
            "at the 250 ms ceiling underestimate the true ratio. Shots on "
            "the auto-exposure fallback (phone exposure 0) are excluded; "
            "photos from app versions without the lens field are grouped "
            "without a lens label.</p>"
            "</div>"
        )

    @app.get("/admin/photos", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_photos():
        data = _photo_stats(500)
        count = data["count"]
        mean, std, entropy = data["mean"], data["std"], data["entropy"]

        def stat_card(value, label):
            shown = "–" if value is None else value
            return f"<div class='pcard'><div class='num'>{shown}</div><div class='lbl'>{escape(label)}</div></div>"

        if count:
            summary = (
                f"<p class='range'>Analyzing the latest {count} photo"
                f"{'s' if count > 1 else ''}"
                + (f", from <time class='ts' datetime='{data['first']}'>{escape(data['first'])}</time>"
                   f" to <time class='ts' datetime='{data['last']}'>{escape(data['last'])}</time>."
                   if data["first"] else ".")
            )
        else:
            summary = "<p class='range'>No photos captured yet — take a photo with the live camera to feed this page.</p>"

        tiles_note = (
            "Bright and dark tiles count the 16×14 areas that are fully "
            "clipped (max brightness / fully dark)."
        )
        torch_mean = data["mean_by_torch"]
        torch_std = data["std_by_torch"]
        torch_split_panels = ""
        if torch_mean["on"]["count"] and torch_mean["off"]["count"]:
            def _torch_histogram(stat: dict, torch_key: str) -> str:
                return (
                    _svg_histogram(stat[torch_key]["hist"], "0", "255")
                    + f"<p class='note'>Torch {torch_key}: {stat[torch_key]['count']} photo"
                    f"{'s' if stat[torch_key]['count'] > 1 else ''}"
                    f", avg {stat[torch_key]['avg']}, p50 {stat[torch_key]['p50']}</p>"
                )

            torch_split_panels = (
                "<div class='panel'><h2>Brightness (mean) — torch on vs off</h2>"
                + _torch_histogram(torch_mean, "on")
                + _torch_histogram(torch_mean, "off")
                + "<p class='note'>A torch-lit photo is a different population; "
                  "these only appear once both lamp states have photos.</p>"
                "</div>"
                "<div class='panel'><h2>Contrast (std) — torch on vs off</h2>"
                + _torch_histogram(torch_std, "on")
                + _torch_histogram(torch_std, "off")
                + "</div>"
            )
        reasons = data["image_reasons"]
        without_note = (
            "<p class='note'>Photos without analysis — reasons: "
            + ", ".join(
                f"{escape(reason)} ×{times}"
                for reason, times in sorted(reasons.items(), key=lambda kv: -kv[1])
            )
            + ".</p>"
        ) if reasons else ""
        return HTMLResponse(
            _PAGE
            + "<h1>Photo analysis</h1>"
            + summary
            + "<div class='pcards'>"
            + stat_card(count, "Photos analyzed")
            + stat_card(data["without_image"], "Captured without analysis")
            + stat_card(mean.get("avg"), "Mean brightness (0–255)")
            + stat_card(std.get("avg"), "Contrast — std (0–255)")
            + stat_card(entropy.get("avg"), "Entropy (0–2)")
            + stat_card(data["tiles_bright"].get("avg"), "Bright tiles avg (of 224)")
            + stat_card(data["tiles_dark"].get("avg"), "Dark tiles avg (of 224)")
            + "</div>"
            + without_note
            + _sensor_ratio_panel(data)
            + "<div class='pgrid'>"
            + "<div class='panel'><h2>Brightness distribution (mean)</h2>"
            + _svg_histogram(mean["hist"], "0", "255")
            + (f"<p class='note'>avg {mean['avg']} · p50 {mean['p50']} · p5 {mean['p5']} · p95 {mean['p95']}</p>"
               if count else "")
            + "</div>"
            + "<div class='panel'><h2>Contrast distribution (std)</h2>"
            + _svg_histogram(std["hist"], "0", "255")
            + (f"<p class='note'>avg {std['avg']} · p50 {std['p50']} · p95 {std['p95']}</p>"
               if count else "")
            + "</div>"
            + torch_split_panels
            + "<div class='panel'><h2>Entropy distribution</h2>"
            + _svg_histogram(entropy["hist"], "0.0", "2.0")
            + (f"<p class='note'>avg {entropy['avg']} · p50 {entropy['p50']} (detail richness)</p>"
               if count else "")
            + "</div>"
            + "<div class='panel'><h2>Average brightness by band (top → bottom)</h2>"
            + _svg_bands(data["bands_avg"])
            + "<p class='note'>Each band averages two pixel rows of tiles; the profile reveals dark skies or bright floors across shots.</p>"
            + "</div>"
            + "<div class='panel'><h2>Pixel value mix</h2>"
            + _svg_vals_mix(data["vals_avg_pct"])
            + "<p class='note'>Share of the four Game Boy Camera sensor values across all analyzed photos.</p>"
            + "</div>"
            + "<div class='panel'><h2>Most used capture settings</h2>"
            + _settings_rows(data["palettes"], count, "Palette")
            + _settings_rows(data["exposure_us"], count, "Exposure (µs)")
            + _settings_rows(data["phone_exposure_us"], count, "Phone sensor exposure (µs)")
            + _settings_rows(data["torch"], count, "Phone torch")
            + _settings_rows(data["sources"], count, "Source")
            + _settings_rows(data["contrast_levels"], count, "Contrast level")
            + _settings_rows(data["effect_modes"], count, "Effect mode")
            + _settings_rows(data["effect_strengths"], count, "Effect strength")
            + "<p class='note'>" + tiles_note + "</p>"
            + "</div>"
            + "</div>"
            + _PAGE_FOOT
        )

    def _version_key(version: str | None) -> tuple:
        """Numeric key for dotted versions ("1.9.1" -> (1, 9, 1)); unknown
        or malformed values sort below everything real."""
        try:
            return tuple(int(part) for part in str(version).split("."))
        except (ValueError, TypeError):
            return (-1,)

    @app.get("/admin/installs", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_installs():
        installs = storage.list_installs()
        # The freshest app version observed on any install: installs below
        # it are the users to nudge towards the latest release.
        newest = max((_version_key(i.get("latest_version")) for i in installs),
                     default=(-1,))
        def _version_cell(install) -> str:
            version = install.get("latest_version")
            if version is None:
                return "–"
            behind = _version_key(version) < newest
            chip = (f" <span class='chip warn'>behind</span>" if behind else "")
            return f"{escape(str(version))}{chip}"
        rows = "".join(
            "<tr>"
            f"<td><code>{escape(str(install['install_id'])[:8])}…</code></td>"
            f"<td>{_time_cell(install['first_seen'])}</td>"
            f"<td>{_time_cell(install['last_seen'])}</td>"
            f"<td>{install['events']}</td>"
            f"<td>{_version_cell(install)}</td>"
            "</tr>"
            for install in installs
        )
        return HTMLResponse(
            _PAGE
            + "<h1>Installs</h1>"
            + (
                "<table><tr><th>Install</th><th>First seen</th><th>Last seen</th>"
                f"<th>Events</th><th>Latest app version</th></tr>{rows}</table>"
                if rows
                else "<p>No events yet.</p>"
            )
            + _PAGE_FOOT
        )

    @app.get("/admin/live", response_class=HTMLResponse, dependencies=[Depends(require_admin)])
    def admin_live():
        return HTMLResponse(_LIVE_PAGE)

    # ---- Data export (bulk retrieval for offline analysis) ---------------

    @app.get("/admin/export/events", dependencies=[Depends(require_admin)])
    def admin_export_events(
        days: int | None = Query(default=None, ge=0, le=100000),
    ):
        # Bounded: an unbounded days value Overflowed timedelta into a 500.
        # Fetch one row past the cap so silent truncation is detectable.
        export_cap = 50000
        events = storage.export_events(since_days=days, limit=export_cap + 1)
        truncated = len(events) > export_cap
        if truncated:
            events = events[:export_cap]
        return Response(
            content=json.dumps(events, ensure_ascii=False, indent=2),
            media_type="application/json",
            headers={
                "Content-Disposition": 'attachment; filename="events.json"',
                "X-Truncated": "true" if truncated else "false",
            },
        )

    @app.get("/admin/export/database", dependencies=[Depends(require_admin)])
    def admin_export_database():
        handle = tempfile.NamedTemporaryFile(
            prefix="collector-export-", suffix=".sqlite3", delete=False
        )
        handle.close()
        try:
            storage.backup_to(handle.name)
        except Exception:
            # Never leave an orphan export file behind on failure.
            if os.path.exists(handle.name):
                os.unlink(handle.name)
            raise
        return FileResponse(
            handle.name,
            media_type="application/x-sqlite3",
            filename="collector.sqlite3",
            background=BackgroundTask(lambda: os.path.exists(handle.name) and os.unlink(handle.name)),
        )

    return app
