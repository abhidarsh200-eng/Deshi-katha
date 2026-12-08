"""
GramToon Studio — Free Multi-Character Hindi Voiceover Generator (edge-tts)
-------------------------------------------------------------------------
100% Free & Unlimited Microsoft Edge Neural Hindi TTS!
Generates:
  1. Full comedy voiceover audio (`episode_voice.mp3`)
  2. Exact timestamp & speaker map (`episode_timeline.json`) for your 2D Animation App!

Setup (run once):
  pip install edge-tts

Run:
  python panchayat_voice_gen.py
"""

import asyncio
import json
import os
import re
import subprocess
import edge_tts

# Map each Panchayat character to a distinct pitch & speaking rate
CHARACTER_VOICES = {
    "Pradhan Ji": {"voice": "hi-IN-MadhurNeural", "pitch": "-10Hz", "rate": "-4%"},
    "Sachiv Ji":  {"voice": "hi-IN-MadhurNeural", "pitch": "+0Hz",  "rate": "+2%"},
    "Vikas":      {"voice": "hi-IN-MadhurNeural", "pitch": "+12Hz", "rate": "+8%"},
    "Banrakas":   {"voice": "hi-IN-MadhurNeural", "pitch": "+6Hz",  "rate": "+12%"},
    "Manju Devi": {"voice": "hi-IN-SwaraNeural",  "pitch": "-4Hz",  "rate": "+0%"},
    "Rinki":      {"voice": "hi-IN-SwaraNeural",  "pitch": "+8Hz",  "rate": "+5%"},
}

DEFAULT_VOICE = {"voice": "hi-IN-MadhurNeural", "pitch": "+0Hz", "rate": "+0%"}

# Paste or load your comedy script here
SAMPLE_SCRIPT = """
[SCENE 1: panchayat_bhawan | day]
Pradhan Ji: अरे सचिव जी, कहाँ रह गए? सुबह के नौ बज गए और आप अभी तक चाय की चुस्की ही ले रहे हैं? आज गाँव के इतिहास का सबसे बड़ा दिन है!
Sachiv Ji: प्रधान जी, हर हफ्ते आपका कोई नया ऐतिहासिक दिन निकल आता है। पिछली बार आपने लौकी प्रतियोगिता को ओलंपिक घोषित कर दिया था। अब क्या हो गया?
Pradhan Ji: अरे इस बार मामला एकदम डिजिटल है! आज शाम पाँच बजे बीडीओ साहब निरीक्षण करने आ रहे हैं। हम चौपाल वाले पीपल के पेड़ पर हाई-स्पीड वाई-फाई लगवा रहे हैं।
Sachiv Ji: पीपल के पेड़ पर वाई-फाई? प्रधान जी, वहाँ तो गाँव वाले शाम को भूत के डर से जाते तक नहीं, नेट किसको चलाना है? भूतों को?

[SCENE 2: village_chaupal | evening]
Vikas: अरे बनराकस भैया, रास्ते से हटो, मुझे ये वाई-फाई का तार पीपल के पेड़ तक ले जाना है।
Banrakas: सुनो सब गाँव वालों! ये प्रधान और सचिव मिलकर तुम्हारे दिमाग की जासूसी करने का यंत्र लगा रहे हैं! चलो नए शौचालय के बाहर धरना देते हैं!
Vikas: अरे भैया, शौचालय के बाहर कौन धरना देता है? कम से कम जगह तो ढंग की चुन लेते!
"""


def parse_script(script_text: str):
    current_bg = "panchayat_bhawan"
    current_light = "day"
    scene_num = 1
    items = []

    for raw_line in script_text.strip().splitlines():
        line = raw_line.strip()
        if not line:
            continue
        scene_match = re.match(r"^\[SCENE\s+\d+:\s*([^|\]]+)\|?\s*([^\]]*)\]$", line, re.I)
        if scene_match:
            current_bg = scene_match.group(1).strip()
            current_light = (scene_match.group(2) or "day").strip()
            scene_num += 1
            continue
        if ":" in line:
            speaker, text = line.split(":", 1)
            items.append({
                "scene_id": scene_num,
                "bg": current_bg,
                "light": current_light,
                "speaker": speaker.strip(),
                "text": text.strip(),
            })
    return items


def get_mp3_duration_ffprobe(path: str) -> float:
    try:
        out = subprocess.check_output([
            "ffprobe", "-v", "error", "-show_entries", "format=duration",
            "-of", "default=noprint_wrappers=1:nokey=1", path
        ], stderr=subprocess.DEVNULL)
        return float(out.decode().strip())
    except Exception:
        return max(2.5, os.path.getsize(path) / 6000.0)


async def generate_episode(script_text: str, out_mp3="episode_voice.mp3", out_json="episode_timeline.json"):
    os.makedirs("temp_clips", exist_ok=True)
    items = parse_script(script_text)
    if not items:
        print("No dialogue lines found!")
        return

    timeline = []
    clip_files = []
    cur_sec = 0.0

    for idx, item in enumerate(items):
        cfg = CHARACTER_VOICES.get(item["speaker"], DEFAULT_VOICE)
        clip_path = f"temp_clips/line_{idx:03d}.mp3"
        print(f"[{idx + 1}/{len(items)}] {item['speaker']}: {item['text'][:45]}...")

        comm = edge_tts.Communicate(
            text=item["text"],
            voice=cfg["voice"],
            pitch=cfg["pitch"],
            rate=cfg["rate"],
        )
        await comm.save(clip_path)

        dur = get_mp3_duration_ffprobe(clip_path)
        timeline.append({
            "index": idx + 1,
            "scene_id": item["scene_id"],
            "bg": item["bg"],
            "light": item["light"],
            "speaker": item["speaker"],
            "text": item["text"],
            "start_sec": round(cur_sec, 3),
            "end_sec": round(cur_sec + dur, 3),
        })
        cur_sec += dur
        clip_files.append(clip_path)

    # Concatenate MP3 clips cleanly
    with open(out_mp3, "wb") as out_f:
        for cf in clip_files:
            with open(cf, "rb") as in_f:
                out_f.write(in_f.read())

    with open(out_json, "w", encoding="utf-8") as jf:
        json.dump({"total_duration": round(cur_sec, 3), "timeline": timeline}, jf, ensure_ascii=False, indent=2)

    print(f"\nDONE! Saved:\n  Audio: {out_mp3} ({cur_sec:.1f}s)\n  Timeline JSON: {out_json}")


if __name__ == "__main__":
    asyncio.run(generate_episode(SAMPLE_SCRIPT))