package com.cms.admin.media.service;

import com.cms.admin.contentimage.domain.ImageOwnerType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.core.Authentication;

import java.util.Collection;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 공급자 누락·중복이 컨텍스트 시작을 막는지 고정한다(PLAN-image-usage-provider.md F2). 실제 공급자 3개의 등록은 전체 컨텍스트를 쓰는 통합 시험이
 * 기동으로 확인한다.
 */
class ImageUsageProvidersTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withBean(ImageUsageProviders.class);

    @Test
    @DisplayName("모든 소유자 종류에 공급자가 하나씩이면 시작하고, 원문 종류로 찾는다(모르는 값·대소문자 다름은 빈 값)")
    void startsWhenEveryTypeHasOneProvider() {
        runner.withBean("post", ImageUsageProvider.class, () -> fake(ImageOwnerType.POST))
                .withBean("banner", ImageUsageProvider.class, () -> fake(ImageOwnerType.BANNER))
                .withBean("popup", ImageUsageProvider.class, () -> fake(ImageOwnerType.POPUP))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ImageUsageProviders providers = context.getBean(ImageUsageProviders.class);
                    assertThat(providers.find("BANNER")).get().extracting(ImageUsageProvider::ownerType).isEqualTo(ImageOwnerType.BANNER);
                    assertThat(providers.find("banner")).isEmpty();
                    assertThat(providers.find("LEGACY")).isEmpty();
                    assertThat(providers.find(null)).isEmpty();
                });
    }

    @Test
    @DisplayName("공급자가 빠진 소유자 종류가 있으면 컨텍스트 시작이 실패하고 메시지에 그 종류가 있다")
    void failsWhenProviderMissing() {
        runner.withBean("post", ImageUsageProvider.class, () -> fake(ImageOwnerType.POST))
                .withBean("banner", ImageUsageProvider.class, () -> fake(ImageOwnerType.BANNER))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class).hasMessageContaining("POPUP");
                });
    }

    @Test
    @DisplayName("같은 소유자 종류의 공급자가 둘이면 컨텍스트 시작이 실패한다")
    void failsWhenProviderDuplicated() {
        runner.withBean("post", ImageUsageProvider.class, () -> fake(ImageOwnerType.POST))
                .withBean("banner", ImageUsageProvider.class, () -> fake(ImageOwnerType.BANNER))
                .withBean("popup", ImageUsageProvider.class, () -> fake(ImageOwnerType.POPUP))
                .withBean("popup2", ImageUsageProvider.class, () -> fake(ImageOwnerType.POPUP))
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class).hasMessageContaining("겹칩니다").hasMessageContaining("POPUP");
                });
    }

    private static ImageUsageProvider fake(ImageOwnerType type) {
        return new ImageUsageProvider() {
            @Override
            public ImageOwnerType ownerType() {
                return type;
            }

            @Override
            public String kindName() {
                return type.name();
            }

            @Override
            public Map<Long, String> labels(Collection<Long> ownerIds, Authentication authentication) {
                return Map.of();
            }
        };
    }
}
