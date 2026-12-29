use std::env;
use std::fs;
use std::io::{self, Write};
use std::path::PathBuf;
use std::time::Instant;

use tinyasr::{Models, Transcription, Word};

fn escape_json(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 8);
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => {
                out.push_str(&format!("\\u{:04x}", c as u32));
            }
            c => out.push(c),
        }
    }
    out
}

fn words_to_json(words: &[Word]) -> String {
    let mut out = String::with_capacity(words.len() * 48 + 2);
    out.push('[');
    for (i, w) in words.iter().enumerate() {
        if i > 0 {
            out.push(',');
        }
        out.push_str("{\"text\":\"");
        out.push_str(&escape_json(&w.text));
        out.push_str(&format!(
            "\",\"start\":{:.3},\"end\":{:.3},\"join\":{}}}",
            w.start, w.end, w.join
        ));
    }
    out.push(']');
    out
}

fn read_f32_le(path: &PathBuf) -> Result<Vec<f32>, String> {
    let bytes = fs::read(path).map_err(|e| format!("Failed reading audio file: {e}"))?;
    if bytes.len() < 4 {
        return Ok(Vec::new());
    }
    let count = bytes.len() / 4;
    let mut out = Vec::with_capacity(count);
    for chunk in bytes.chunks_exact(4) {
        out.push(f32::from_le_bytes([chunk[0], chunk[1], chunk[2], chunk[3]]));
    }
    Ok(out)
}

fn main() {
    if let Err(err) = run() {
        eprintln!("TINYASR_ERROR: {err}");
        std::process::exit(1);
    }
}

fn run() -> Result<(), String> {
    let args: Vec<String> = env::args().collect();
    let mut model_path: Option<PathBuf> = None;
    let mut en_model_path: Option<PathBuf> = None;
    let mut vad_path: Option<PathBuf> = None;
    let mut lid_path: Option<PathBuf> = None;
    let mut audio_path: Option<PathBuf> = None;
    let mut out_path: Option<PathBuf> = None;
    let mut lang = String::from("fa");
    let mut beam: usize = 4;
    let mut threads: usize = 4;
    let mut context_terms = String::new();

    let mut i = 1;
    while i < args.len() {
        match args[i].as_str() {
            "--model" if i + 1 < args.len() => { model_path = Some(PathBuf::from(&args[i + 1])); i += 2; }
            "--en-model" if i + 1 < args.len() => { en_model_path = Some(PathBuf::from(&args[i + 1])); i += 2; }
            "--vad" if i + 1 < args.len() => { vad_path = Some(PathBuf::from(&args[i + 1])); i += 2; }
            "--lid" if i + 1 < args.len() => { lid_path = Some(PathBuf::from(&args[i + 1])); i += 2; }
            "--audio" if i + 1 < args.len() => { audio_path = Some(PathBuf::from(&args[i + 1])); i += 2; }
            "--out" if i + 1 < args.len() => { out_path = Some(PathBuf::from(&args[i + 1])); i += 2; }
            "--lang" if i + 1 < args.len() => { lang = args[i + 1].clone(); i += 2; }
            "--beam" if i + 1 < args.len() => { beam = args[i + 1].parse().unwrap_or(4).max(1); i += 2; }
            "--threads" if i + 1 < args.len() => { threads = args[i + 1].parse().unwrap_or(4).clamp(1, 16); i += 2; }
            "--context" if i + 1 < args.len() => { context_terms = args[i + 1].clone(); i += 2; }
            "--version" => {
                println!("tinyasr-cli 2.0.0 (api v{})", tinyasr::version());
                return Ok(());
            }
            other => {
                return Err(format!("Unknown argument: {other}"));
            }
        }
    }

    let vad = vad_path.ok_or("Missing --vad")?;
    let audio = audio_path.ok_or("Missing --audio")?;
    let out = out_path.ok_or("Missing --out")?;

    let samples = read_f32_le(&audio)?;
    let total_sec = samples.len() as f64 / 16_000.0;

    // Auto language detection between Persian (fa) and English (en) using bundled tinylid.bin
    let resolved_lang = if lang.eq_ignore_ascii_case("auto") {
        if let Some(ref lp) = lid_path {
            let lid_bytes = fs::read(lp).map_err(|e| format!("Failed reading tinylid: {e}"))?;
            let vad_bytes = fs::read(&vad).map_err(|e| format!("Failed reading vad: {e}"))?;
            let mut lid = tinyasr::lid::Model::from_bytes(&lid_bytes)
                .map_err(|e| format!("tinylid load failed: {e}"))?;
            lid.set_vad(&vad_bytes).map_err(|e| format!("tinylid vad failed: {e}"))?;
            let probe_len = samples.len().min(16_000 * 30);
            let detected = lid
                .detect(&samples[..probe_len], &["fa", "en"])
                .map(|(code, _p)| code)
                .unwrap_or_else(|| String::from("fa"));
            println!("LANG {detected}");
            let _ = io::stdout().flush();
            detected
        } else {
            String::from("fa")
        }
    } else {
        lang
    };

    let selected_model = if resolved_lang.eq_ignore_ascii_case("en") {
        en_model_path.or(model_path).ok_or("Missing --model / --en-model")?
    } else {
        model_path.ok_or("Missing --model")?
    };

    let t_load = Instant::now();
    let mut models = Models::load_file(&selected_model, &vad)
        .map_err(|e| format!("Models::load_file failed: {e}"))?;
    models.set_threads(threads);
    let load_ms = t_load.elapsed().as_millis();

    let t_run = Instant::now();
    let mut tr = Transcription::new(&models, &resolved_lang, beam)
        .map_err(|e| format!("Transcription::new failed: {e}"))?;

    if !context_terms.trim().is_empty() {
        tr.set_context(&[(context_terms.as_str(), 2.0)], 1.3);
    }

    let mut all_words: Vec<Word> = Vec::new();
    let slice_len = 32_000usize; // 2.0s slices for smooth real-time progress
    let mut offset = 0usize;
    let stdout = io::stdout();
    let mut handle = stdout.lock();

    while offset < samples.len() {
        let end = (offset + slice_len).min(samples.len());
        tr.push(&samples[offset..end]);
        offset = end;

        for piece in tr.by_ref() {
            if !piece.is_empty() {
                let piece_text: String = piece.iter().map(|w| w.text.as_str()).collect::<Vec<_>>().join(" ");
                let _ = writeln!(handle, "LIVE {piece_text}");
                all_words.extend(piece);
            }
        }
        if total_sec > 0.0 {
            let decoded_pos = tr.position().max(0.0) as f64;
            let pushed_pos = offset as f64 / 16_000.0;
            let frac = ((decoded_pos * 0.70 + pushed_pos * 0.30) / total_sec).clamp(0.0, 0.96);
            let _ = writeln!(handle, "PROGRESS {:.4}", frac);
            let _ = handle.flush();
        }
    }

    tr.finish();
    for piece in tr.by_ref() {
        if !piece.is_empty() {
            let piece_text: String = piece.iter().map(|w| w.text.as_str()).collect::<Vec<_>>().join(" ");
            let _ = writeln!(handle, "LIVE {piece_text}");
            all_words.extend(piece);
        }
    }

    let run_ms = t_run.elapsed().as_millis();
    let _ = writeln!(handle, "PROGRESS 1.0000");
    let _ = writeln!(
        handle,
        "STATS load_ms={} run_ms={} words={} lang={} audio_sec={:.2}",
        load_ms,
        run_ms,
        all_words.len(),
        resolved_lang,
        total_sec
    );
    let _ = handle.flush();

    let json = format!(
        "{{\"language\":\"{}\",\"loadMs\":{},\"runMs\":{},\"audioSec\":{:.3},\"words\":{}}}",
        escape_json(&resolved_lang),
        load_ms,
        run_ms,
        total_sec,
        words_to_json(&all_words)
    );
    fs::write(&out, json).map_err(|e| format!("Failed writing output JSON: {e}"))?;
    Ok(())
}
