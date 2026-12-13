"""Build the standalone browser player, leaving packaged app policies unchanged."""
from pathlib import Path
import shutil
import sys

here = Path(__file__).resolve().parent
source = here.parent / "desktop" / "renderer"
target = Path(sys.argv[1]) if len(sys.argv)>1 else here / "watch"
target.mkdir(parents=True, exist_ok=True)
shutil.copytree(source, target, dirs_exist_ok=True)
page = (source / "index.html").read_text()
if "vidora.ac" not in page:
    page = page.replace("frame-src https://www.youtube.com", "frame-src https://embed.sportsbite.org https://vidora.ac https://cinesrc.st https://vidlink.pro https://vidfast.vc https://www.youtube.com")
# The screens load the external players themselves since the guest passcode (Dec 2026); older copies get them added.
if "web-sources.css" not in page:
    page = page.replace("</head>", '<link rel="stylesheet" href="web-sources.css">\n</head>')
if "web-sources.js" not in page:
    page = page.replace('<script src="app.js">', '<script src="web-sources.js"></script>\n<script src="app.js">')
(target / "index.html").write_text(page)
