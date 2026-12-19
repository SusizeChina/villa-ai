package com.villaai.video;

import com.villaai.common.BusinessException;
import javax.sound.sampled.*;
import java.io.*;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** 同一段 PCM 既用于配音，也决定字幕时间，不能用估算秒数裁掉口播。 */
final class VideoNarration {
    record Track(Path audio, Path subtitles, long millis, List<Long> ends) {
        BigDecimal seconds() { return BigDecimal.valueOf(millis, 3); }
    }

    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    // 文本只经 UTF-8 文件传入，绝不拼接到 PowerShell 指令。
    private static final String SPEAK = """
            $ErrorActionPreference='Stop'
            Add-Type -AssemblyName System.Speech
            $speaker = New-Object System.Speech.Synthesis.SpeechSynthesizer
            try {
              $cn = $speaker.GetInstalledVoices() | Where-Object { $_.Enabled -and $_.VoiceInfo.Culture.Name -eq 'zh-CN' } | Select-Object -First 1
              if (!$cn) { throw 'Chinese voice unavailable' }
              $speaker.SelectVoice($cn.VoiceInfo.Name)
              $speaker.Rate = [int]$env:VILLA_SPEECH_RATE
              $i=0
              foreach ($line in [IO.File]::ReadAllLines((Join-Path $PWD 'speech.txt'),[Text.Encoding]::UTF8)) {
                $speaker.SetOutputToWaveFile((Join-Path $PWD ("voice-$i.wav")))
                $speaker.Speak($line)
                $speaker.SetOutputToNull()
                $i++
              }
            } finally { $speaker.Dispose() }
            """;

    static Track synthesize(Path work, List<ScriptJsonParser.Segment> segments, String voice) throws Exception {
        List<String> lines = new ArrayList<>();
        for (var part : segments) {
            String str = part.text().replaceAll("[\\p{Cntrl}{}<>\\\\]", " ").strip();
            while (str.length() > 30) {
                int cut = 28;
                for (int i=27;i>=12;i--) if ("，。！？；、 ".indexOf(str.charAt(i))>=0) { cut=i+1; break; }
                lines.add(str.substring(0,cut));
                str=str.substring(cut).strip();
            }
            if (!str.isBlank()) lines.add(str);
        }
        if (lines.isEmpty() || lines.size()>40 || !String.join("",lines).matches(".*[一-龥].*"))
            throw new BusinessException("缺少有效中文口播文案，无法生成字幕和配音");
        boolean slow = "zh-CN-slow".equals(voice);
        if (WINDOWS) {
            Files.write(work.resolve("speech.txt"),lines,StandardCharsets.UTF_8);
            var command = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand",
                    Base64.getEncoder().encodeToString(SPEAK.getBytes(StandardCharsets.UTF_16LE)));
            command.environment().put("VILLA_SPEECH_RATE",slow ? "-1" : "0");
            speak(work,command);
        } else {
            for (int i=0;i<lines.size();i++) {
                Files.writeString(work.resolve("speech.txt"),lines.get(i),StandardCharsets.UTF_8);
                speak(work,new ProcessBuilder("espeak-ng","-v","cmn","-s",slow ? "135" : "155","-b","1","-w","voice-"+i+".wav","-f","speech.txt"));
            }
        }
        return combine(work,lines);
    }

    static Track combine(Path work, List<String> lines) throws Exception {
        List<Long> ends = new ArrayList<>();
        var pcm = new ByteArrayOutputStream();
        var captions = new StringBuilder();
        AudioFormat format = new AudioFormat(22050,16,1,true,false);
        long end=0;
        for(int i=0;i<lines.size();i++) {
            Path wav=work.resolve("voice-"+i+".wav");
            try(var input=AudioSystem.getAudioInputStream(wav.toFile());
                var converted=AudioSystem.getAudioInputStream(format,input)) {
                byte[] data=converted.readAllBytes();
                var samples=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                int audible=0;
                while(samples.hasRemaining()) if(Math.abs((int)samples.get())>180) audible++;
                if(audible<100) throw new BusinessException("中文配音为空或静音，已停止生成");
                pcm.write(data);
                pcm.write(new byte[4410]);
            }
            long start=end;
            end=pcm.size()*1000L/44100;
            ends.add(end);
            if(end>120000) throw new BusinessException("配音超过两分钟，请缩短模板文案");
            String line=lines.get(i);
            if(line.length()>16) {
                int cut=line.length()/2;
                line=line.substring(0,cut)+"\n"+line.substring(cut);
            }
            captions.append(i+1).append('\n').append(timestamp(start)).append(" --> ").append(timestamp(end))
                    .append('\n').append(line).append("\n\n");
        }
        Path audio=work.resolve("narration.wav"), subtitles=work.resolve("subtitles.srt");
        try(var result=new AudioInputStream(new ByteArrayInputStream(pcm.toByteArray()),format,pcm.size()/2)) {
            AudioSystem.write(result,AudioFileFormat.Type.WAVE,audio.toFile());
        }
        Files.writeString(subtitles,captions,StandardCharsets.UTF_8);
        return new Track(audio,subtitles,end,ends);
    }

    static boolean audible(Path path) throws Exception {
        try (var input = AudioSystem.getAudioInputStream(path.toFile())) {
            byte[] data = input.readAllBytes();
            var buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int audible = 0;
            while (buffer.hasRemaining()) if (Math.abs((int)buffer.get()) > 180) audible++;
            return audible > 2205;
        }
    }

    private static void speak(Path work, ProcessBuilder builder) throws Exception {
        Process p=builder.directory(work.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if(!p.waitFor(90,TimeUnit.SECONDS) || p.exitValue()!=0)
                throw new BusinessException("中文配音失败，请检查服务器中文语音引擎");
        } finally {
            if(p.isAlive()) p.destroyForcibly().waitFor();
        }
    }

    private static String timestamp(long ms) {
        return String.format(Locale.ROOT,"%02d:%02d:%02d,%03d",ms/3600000,ms/60000%60,ms/1000%60,ms%1000);
    }
}
