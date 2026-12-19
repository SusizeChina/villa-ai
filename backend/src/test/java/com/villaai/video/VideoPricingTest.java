package com.villaai.video;

import com.villaai.billing.mapper.UsageLedgerMapper;
import com.villaai.common.BusinessException;
import com.villaai.config.AppProperties;
import com.villaai.prompt.PromptTemplate;
import com.villaai.prompt.PromptTemplateService;
import com.villaai.provider.ProviderService;
import com.villaai.video.mapper.VideoTaskMapper;
import com.villaai.wallet.WalletService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VideoPricingTest {
    @Test void videosPreferredAndOnlyFallbackWhenNeeded() {
        var providers=mock(ProviderService.class);
        var service=new PromptTemplateService(null,null,null,null,null,null,providers);
        Map<String,Object> text=Map.of("id",1L,"capability","TEXT_LLM");
        Map<String,Object> video=Map.of("id",2L,"capability","VIDEO_GEN","clipBilledCny",new BigDecimal("0.50"));
        when(providers.listAvailableModelsForStudio()).thenReturn(List.of(text,video));
        var template = new PromptTemplate();template.setEngineType("AI_VIDEO_API");
        for (var option:RenderProfile.options(new AppProperties.Video())) {
            assertEquals(new BigDecimal("0.50").multiply(BigDecimal.valueOf(option.shots())),service.planVideo(template,null,null,false,option.shots()));
            assertEquals(2L,template.getVideoModelId());
            assertEquals("AI_VIDEO_API",template.getEngineType());
        }
        assertThrows(BusinessException.class,()->service.planVideo(template,null,999L,false,3));
        assertEquals(BigDecimal.ZERO,service.planVideo(template,null,null,true,3));
        assertEquals("FFMPEG_MASHUP",template.getEngineType());
        template.setEngineType("AI_VIDEO_API");
        when(providers.listAvailableModelsForStudio()).thenReturn(List.of(text));
        assertEquals(BigDecimal.ZERO,service.planVideo(template,null,null,false,3));
        assertEquals("FFMPEG_MASHUP",template.getEngineType());
        assertThrows(BusinessException.class,()->RenderProfile.parse("INVALID"));
    }

    @Test void renderFeeOnlyForLocalTasks() {
        var wallets=mock(WalletService.class);var tasks=mock(VideoTaskMapper.class);var ledger=mock(UsageLedgerMapper.class);
        when(tasks.updateById(any(VideoTask.class))).thenReturn(1);
        var service=new VideoSettlementService(tasks,ledger,wallets);
        var t=new VideoTask();t.setUserId(1L);t.setId(2L);t.setFrozenCny(new BigDecimal("0.17"));
        t.setTotalBilledCny(new BigDecimal("0.005"));t.setRenderFeeCny(new BigDecimal("0.06"));
        service.complete(t);
        verify(wallets).settleTask(1L,2L,t.getFrozenCny(),new BigDecimal("0.065"));
        verify(ledger).insert(any(com.villaai.billing.UsageLedger.class));
        t.setRenderFeeCny(BigDecimal.ZERO);t.setTotalBilledCny(new BigDecimal("2.51"));
        service.complete(t);
        verify(wallets).settleTask(1L,2L,t.getFrozenCny(),new BigDecimal("2.51"));
        verifyNoMoreInteractions(ledger);
    }
}
