# FOF TV Web

Serve the contents of watch/ from a private HTTPS site or run `python3 -m http.server 8080 --bind 127.0.0.1 --directory watch` from the folder containing this guide and visit http://127.0.0.1:8080. Use the existing account and select a profile. The screenshots use sample viewing history.

## Browser build

In the source repository run `python3 web/build-watch.py`. The output in web/watch/ is separate from the account portal. Do not deploy the source tree. Keep caption files private and outside source control. Rebuilding retains prepared tracks.

On any movie or show detail screen, open **Playback sources**. The existing account's direct sources come first. The four optional third-party players are off initially. Enable only authorized providers. This sends the TMDB ID, episode and requested start position to the selected service. External players can show ads and use their own captions. Their integration can fail if they block framing or sandboxing. The optional title ID field corrects missing catalog mappings.

Preferences and start/error counts stay in this browser per profile. The player saves progress through the existing account path when supported playback events supply time and duration. Try next switches players. A signaled error or 30 seconds without updates after playback starts can advance to another player. A silent frame may require manual switching. No live success rate has been established. Watch parties and automatic subtitle synchronization inside third-party frames are unverified.

## Optional caption preparation

Direct playback uses embedded English and OpenSubtitles. For media you may process, prepare additional English tracks before viewing. Install FFmpeg and run the following in the directory containing prepare-captions.py. Use the IMDb ID alone for movies or append season and episode for shows. Use the exact release. Serve tracks only to authorized viewers.

- `python3 prepare-captions.py tt3281796-5-7 subdl` uses SUBDL_API_KEY in the environment.
- `python3 prepare-captions.py tt3281796-5-7 subsource --subtitle-id NUMBER` requires SUBSOURCE_API_KEY and the matching English track ID.
- Add `--file captions.srt` to import an existing file instead. Add `--media local.mp4` for optional local ffsubsync alignment.
- `python3 prepare-captions.py tt3281796-5-7 translation --media local.mp4` requires the Whisper CLI and medium model. Review output before use. This is offline translation, not simultaneous interpretation.

The browser ranks prepared tracks and available OpenSubtitles cues by approximate runtime coverage and common untranslated dialogue labels. Embedded captions still take priority. API credentials must never be placed in the web folder.

## Tests

Run `node web/watch-test.cjs` after building with Playwright and Chromium installed. CHROME_PATH can point to the browser executable. Requests are intercepted. Run desktop/test/*.test.js individually with Node. Before deployment, check real sign-in, profile isolation, episode identity, resumed positions, embedded captions, translated scenes, device casting and each permitted provider using authorized test titles.
