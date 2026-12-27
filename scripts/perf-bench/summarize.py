from pathlib import Path
import json,sys,statistics as st
root=Path(sys.argv[1]); clips=json.loads((root/'replay.json').read_text())
def p95(v): return sorted(v)[max(0,__import__('math').ceil(len(v)*.95)-1)] if v else None
measurements={}
for ref in ('old','new'):
    voice=(root/f'{ref}-voice.log').read_text(errors='replace') if (root/f'{ref}-voice.log').exists() else ''
    game=(root/f'{ref}-game.log').read_text(errors='replace') if (root/f'{ref}-game.log').exists() else ''
    events=[]
    for line in voice.splitlines():
        try:
            row=json.loads(line.strip()); 
            if 'selected' in row and 'wall_ms' in row:events.append(row)
        except (ValueError,TypeError):pass
    matches={}
    for clip in clips:
        for e in events:
            if clip['start_ms'] <= e['end_ms'] < clip['clip_end_ms'] and clip['expected'] in [v.rsplit('(',1)[0] for v in e['selected']]:
                matches[clip['file']]=max(0,e['wall_ms']-clip['speech_end_ms']);break
    measurements[ref]=matches
    data=[json.loads(line.split('PERF_JSON ',1)[1]) for line in game.splitlines() if 'PERF_JSON ' in line]
    print('BENCH_RESULT',ref,json.dumps({'game':data,'game_complete':'PERF_COMPLETE' in game,'mic':[x for x in game.splitlines() if 'PERF_MIC' in x],'voice_preflight':[x for x in voice.splitlines() if 'PREFLIGHT hybrid' in x],'voice_complete':'LIVE_REPLAY' in voice,'correct':len(matches),'total':len(clips),'voice_p95_ms':p95(list(matches.values())),'voice_median_ms':st.median(matches.values()) if matches else None},ensure_ascii=False))
paired=sorted(set(measurements['old'])&set(measurements['new']))
print('BENCH_PAIRED',json.dumps({'source':clips[0]['source'] if clips else None,'count':len(paired),'old_median_ms':st.median([measurements['old'][k] for k in paired]) if paired else None,'new_median_ms':st.median([measurements['new'][k] for k in paired]) if paired else None,'old_p95_ms':p95([measurements['old'][k] for k in paired]),'new_p95_ms':p95([measurements['new'][k] for k in paired])}))
