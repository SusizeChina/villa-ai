package com.villaai.video;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.villaai.billing.BillingService;
import com.villaai.billing.UsageLedger;
import com.villaai.config.AppProperties;
import com.villaai.prompt.PromptTemplate;
import com.villaai.provider.*;
import com.villaai.provider.mapper.AiModelMapper;
import com.villaai.provider.mapper.AiProviderMapper;
import com.villaai.storage.LocalFileStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import com.sun.net.httpserver.HttpServer;
import com.villaai.common.AesGcmCrypto;
import org.springframework.web.client.RestClient;
import com.villaai.video.mapper.VideoTaskMapper;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class IllustratedVideoTest {
    @Test
    void renderLocalProfiles(@TempDir Path dir) throws Exception {
        assumeTrue(Boolean.getBoolean("villa.renderTest"), "Use -Dvilla.renderTest=true with FFmpeg installed");
        var models = mock(AiModelMapper.class);
        var providers = mock(AiProviderMapper.class);
        var gateway = mock(LlmGateway.class);
        var billing = mock(BillingService.class);
        var props = new AppProperties();
        props.getStorage().setLocalRoot(dir.toString());
        var storage = new LocalFileStorageService(props, null);
        var model = new AiModel(); model.setProviderId(4L);
        when(models.selectById(1L)).thenReturn(model);
        when(providers.selectById(4L)).thenReturn(new AiProvider());
        String text = """
            {"douyin_title":"三代同堂，先看两条动线","segments":[
              {"text":"面宽十二米，三代人怎么住得舒心？","durationSec":4},
              {"text":"让老人房靠近公卫，晚起夜少绕路。","durationSec":4},
              {"text":"再把孩子的书房和客厅错开，动静分区。","durationSec":4}]}
            """;
        when(gateway.chat(any(),any(),anyString(),anyString())).thenReturn(new LlmResponse(text,100,80,180,10,false));
        var usage = new UsageLedger(); usage.setCostCny(BigDecimal.ONE); usage.setBilledCny(BigDecimal.ONE);
        when(billing.recordLlmUsage(any(),any(),any(),any(),any(),any())).thenReturn(usage);
        var engine = new FfmpegMashupEngine(models,providers,gateway,billing,storage,props,new ObjectMapper());
        var template = new PromptTemplate(); template.setName("二层新中式 · 12×10米"); template.setSystemPrompt("{{户型}}"); template.setLlmModelId(1L);
        var task = new VideoTask(); task.setBatchId("test-12345");task.setBatchIndex(1);task.setTaskNo("sample");
        var vars = Map.of("户型","四室，三代同住","尺寸","12×10米","地区","湖南长沙");
        for (RenderProfile profile : RenderProfile.values()) {
            task.setComplexity(profile.name());
            task.setTaskNo("illustration-" + profile.name());
            var out = engine.execute(task,template,List.of(),vars,(st,n)->{});
            var file = storage.resolveLocalPath(out.storedFile().storagePath());
            var probe = new ProcessBuilder("ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height,r_frame_rate,duration", "-of", "csv=p=0", file.toString()).start();
            String info = new String(probe.getInputStream().readAllBytes()).trim();
            assertEquals(0, probe.waitFor());
            assertTrue(info.startsWith(profile.width+","+profile.height+","+profile.fps+"/1,"), info);
            assertEquals(out.durationSec().doubleValue(),Double.parseDouble(info.split(",")[3]),0.09);
            var decode = new ProcessBuilder("ffmpeg","-v","error","-i",file.toString(),"-map","0:a:0","-f","s16le","-").start();
            var samples=decode.getInputStream().readAllBytes();
            assertEquals(0,decode.waitFor());
            assertTrue(samples.length>44100 && !Arrays.equals(samples,new byte[samples.length]));
            if (System.getProperty("villa.output") != null) Files.copy(file, Path.of(System.getProperty("villa.output"),file.getFileName().toString()),StandardCopyOption.REPLACE_EXISTING);
        }
        var asset = new MediaAsset();asset.setMediaType("IMAGE");asset.setStoragePath("assets/test.png");
        new VillaIllustration(template,vars).paint(storage.resolveLocalPath(asset.getStoragePath()),0,3,720);
        task.setTaskNo("with-image"); task.setComplexity("BASIC");
        assertTrue(storage.exists(engine.execute(task,template,List.of(asset),vars,(st,n)->{}).storedFile().storagePath()));
        // 本地 HTTP 桩覆盖无素材视频生成、原生音频与静音补录，绝不请求真实厂商。
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        String base="http://127.0.0.1:"+server.getAddress().getPort();
        var requests = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var media = storage.resolveLocalPath("assets/test.png");
        for (int n=0;n<3;n++) {
            Path mp4=dir.resolve("source-"+n+".mp4");
            var words = ScriptJsonParser.parse(new ObjectMapper(),text,vars).segments().get(n);
            var voice = VideoNarration.synthesize(Files.createDirectory(dir.resolve("tts-"+n)),List.of(words),null);
            var cmd = new ArrayList<>(List.of("ffmpeg","-loglevel","error","-loop","1","-i",media.toString()));
            if(n!=1) cmd.addAll(List.of("-i",voice.audio().toString(),"-c:a","aac"));
            cmd.addAll(List.of("-t","5","-pix_fmt","yuv420p","-preset","ultrafast",mp4.toString()));
            assertEquals(0,new ProcessBuilder(cmd).inheritIO().start().waitFor());
            server.createContext("/clip-"+n, response -> {
                response.sendResponseHeaders(200,Files.size(mp4));
                try(var os=response.getResponseBody()) {Files.copy(mp4,os);}
            });
        }
        server.createContext("/videos/generations",response -> {
            int index=requests.size();
            requests.add(new String(response.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            var body=new ObjectMapper().writeValueAsBytes(Map.of("data",List.of(Map.of("url",base+"/clip-"+index))));
            response.getResponseHeaders().set("Content-Type","application/json");
            response.sendResponseHeaders(200,body.length);
            try(var os=response.getResponseBody()){os.write(body);}
        });
        server.start();
        try {
            var provider=new AiProvider();provider.setProviderCode("sub2api");provider.setBaseUrl(base);provider.setEnabled(1);provider.setApiKeyEncrypted("test");
            when(providers.selectById(4L)).thenReturn(provider);
            var crypto=mock(AesGcmCrypto.class);when(crypto.decrypt("test")).thenReturn("test");
            model.setCapability("TEXT_LLM");
            var video=new AiModel();video.setProviderId(4L);video.setModelCode("test-video");video.setEnabled(1);video.setCapability("VIDEO_GEN");video.setUnitPriceCny(BigDecimal.ONE);
            when(models.selectById(2L)).thenReturn(video);
            when(billing.recordVideoApiUsage(any(),any(),any(),any(),any(),anyInt())).thenReturn(usage);
            template.setVideoModelId(2L);task.setTaskNo("ai-test");
            var ai = new AiVideoApiEngine(models,providers,mock(VideoTaskMapper.class),gateway,billing,storage,crypto,RestClient.create(),new ObjectMapper(),engine);
            var result=ai.execute(task,template,List.of(),vars,(st,n)->{});
            assertEquals(3,requests.size());
            assertTrue(requests.stream().allMatch(r->r.contains("普通话") && r.contains("禁止动画") && !r.contains("image")));
            assertEquals(0,result.billedCny().compareTo(new BigDecimal("4")));
            assertTrue(storage.exists(result.storedFile().storagePath()));
        } finally {server.stop(0);}
    }
}
