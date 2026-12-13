"""Prepare English tracks offline for media you may process. Keys stay on the operator's machine."""
import argparse
import io
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from urllib.parse import urlencode
from urllib.request import Request, build_opener, HTTPRedirectHandler
from zipfile import ZipFile, is_zipfile

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None

def download(url, headers):
    try:
        with build_opener(NoRedirect).open(Request(url, headers=headers), timeout=15) as response:
            payload = response.read(4_000_001)
    except OSError:
        raise SystemExit("Provider request failed. Check the API key, download permission and limit.") from None
    if len(payload)>4_000_000:
        raise SystemExit("Caption file exceeds the size limit.")
    return payload

def subdl(imdb, season, episode):
    key = os.environ['SUBDL_API_KEY']
    params = dict(api_key=key, imdb_id=imdb, languages='EN', type='tv' if season else 'movie')
    if season:
        params.update(season_number=season, episode_number=episode)
    data = json.loads(download('https://api.subdl.com/api/v1/subtitles?' + urlencode(params), {}))
    for track in data.get('subtitles') or []:
        if track.get('full_season') or not re.fullmatch(r'/subtitle/[0-9-]+\.zip', track.get('url','')):
            continue
        if season and (str(track.get('season'))!=season or str(track.get('episode'))!=episode):
            continue
        return download('https://dl.subdl.com'+track['url'], {'x-api-key':key})
    raise SystemExit('No matching single-release English track.')

def unpack(data):
    if not is_zipfile(io.BytesIO(data)):
        return data
    with ZipFile(io.BytesIO(data)) as archive:
        tracks=[x for x in archive.infolist() if x.filename.lower().endswith(('.srt','.vtt')) and x.file_size<2_000_000]
        if len(tracks)!=1:
            raise SystemExit('Select a single subtitle file for this episode.')
        return archive.read(tracks[0])

def run():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('title',help='IMDb ID or IMDb ID followed by -season-episode')
    p.add_argument('provider',choices=['subdl','subsource','translation'])
    p.add_argument('--file',type=Path,help='Use an existing SRT, VTT or single-track ZIP')
    p.add_argument('--subtitle-id',type=int,help='English SubSource subtitle ID for this exact release')
    p.add_argument('--media',type=Path,help='Local media for Whisper translation or ffsubsync alignment')
    p.add_argument('--root',type=Path,default=Path(__file__).resolve().parent/'watch')
    args=p.parse_args()
    match=re.fullmatch(r'(tt[0-9]{5,})(?:-([1-9][0-9]*)-([1-9][0-9]*))?',args.title)
    if not match:
        p.error('Invalid movie or episode ID')
    imdb,season,episode=match.groups()
    if args.media and not args.media.is_file():
        p.error('A local media file is required')
    dest=args.root/'captions'/('series' if season else 'movie')/args.title
    with tempfile.TemporaryDirectory() as tmp:
        src=Path(tmp)/'input.srt'
        if args.file:
            if args.file.stat().st_size>4_000_000:
                p.error('File too large')
            src.write_bytes(unpack(args.file.read_bytes()))
        elif args.provider=='subdl':
            src.write_bytes(unpack(subdl(imdb,season,episode)))
        elif args.provider=='subsource':
            if not args.subtitle_id or args.subtitle_id<1:
                p.error('Supply the exact SubSource subtitle ID')
            src.write_bytes(unpack(download(f'https://api.subsource.net/api/v1/subtitles/{args.subtitle_id}/download',{'X-API-Key':os.environ['SUBSOURCE_API_KEY']})))
        else:
            if not args.media:
                p.error('Supply a local media file')
            subprocess.run(['whisper',str(args.media.resolve()),'--model','medium','--task','translate','--output_format','srt','--output_dir',tmp],check=True)
            src=Path(tmp)/(args.media.stem+'.srt')
        if args.media and args.provider!='translation':
            aligned=Path(tmp)/'aligned.srt'
            subprocess.run(['ffsubsync',str(args.media.resolve()),'-i',str(src),'-o',str(aligned)],check=True)
            src=aligned
        result=subprocess.check_output(['ffmpeg','-v','error','-nostdin','-protocol_whitelist','file','-f','webvtt' if src.read_bytes().lstrip(b"\xef\xbb\xbf").startswith(b'WEBVTT') else 'srt','-i',str(src),'-f','webvtt','pipe:1'])
        if b'-->' not in result or len(result)>2_000_000:
            p.error('Invalid captions')
        dest.mkdir(parents=True,exist_ok=True)
        (dest/(args.provider+'.vtt')).write_bytes(result)

if __name__=='__main__':
    run()
