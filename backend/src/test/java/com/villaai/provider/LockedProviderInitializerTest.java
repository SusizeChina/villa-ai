package com.villaai.provider;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.villaai.common.AesGcmCrypto;
import com.villaai.config.AppProperties;
import com.villaai.provider.mapper.AiProviderMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LockedProviderInitializerTest {
    @Test
    void initializesOnceAndRotatesOnlyInLockedMode() throws Exception {
        var props = new AppProperties();
        props.getCrypto().setMasterKey("unit-test");
        var crypto = new AesGcmCrypto(props);
        var mapper = mock(AiProviderMapper.class);
        var env = new MockEnvironment().withProperty("NEXT_PUBLIC_PROVIDER_MODE", "locked")
                .withProperty("NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL", "https://example.invalid/v1")
                .withProperty("NEXT_PUBLIC_LOCKED_PROVIDER_API_KEY", "test-key-initial");
        var runner = new LockedProviderInitializer(mapper, crypto, env);
        var seed = new AiProvider();
        seed.setId(4L);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(seed);
        runner.run(null);
        var saved = ArgumentCaptor.forClass(AiProvider.class);
        verify(mapper).updateById(saved.capture());
        var row = saved.getValue();
        assertEquals(4L, row.getId());
        assertEquals("https://example.invalid/v1", row.getBaseUrl());
        assertEquals("test-key-initial", crypto.decrypt(row.getApiKeyEncrypted()));
        assertEquals(AesGcmCrypto.maskSecret("test-key-initial"), row.getApiKeyMasked());
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(row);
        runner.run(null);
        verify(mapper, times(1)).updateById(any(AiProvider.class));
        env.setProperty("LOCKED_PROVIDER_API_KEY", "test-key-rotated");
        runner.run(null);
        verify(mapper, times(2)).updateById(saved.capture());
        assertEquals("test-key-rotated", crypto.decrypt(saved.getValue().getApiKeyEncrypted()));
        clearInvocations(mapper);
        env.setProperty("NEXT_PUBLIC_PROVIDER_MODE", "custom");
        runner.run(null);
        env.setProperty("NEXT_PUBLIC_PROVIDER_MODE", "locked");
        env.setProperty("LOCKED_PROVIDER_API_KEY", "");
        runner.run(null);
        verifyNoInteractions(mapper);
    }
}
