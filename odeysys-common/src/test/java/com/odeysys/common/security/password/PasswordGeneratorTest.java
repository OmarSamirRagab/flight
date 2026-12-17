package com.odeysys.common.security.password;

import org.junit.jupiter.api.RepeatedTest;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordGeneratorTest {

    @RepeatedTest(50)
    void followsTheLegacyRule() {
        assertThat(PasswordGenerator.generate())
                .hasSizeBetween(8, 10)
                .containsPattern("[A-Z]")
                .containsPattern("\\d.*\\d")
                .containsPattern("[!@#$%^&*]");
    }
}
