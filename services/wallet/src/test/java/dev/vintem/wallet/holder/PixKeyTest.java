package dev.vintem.wallet.holder;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PixKeyTest {

    @Test
    void normalizesByShape() {
        assertThat(PixKey.normalize(" 529.982.247-25 ")).isEqualTo("52998224725");
        assertThat(PixKey.normalize("52998224725")).isEqualTo("52998224725");
        assertThat(PixKey.normalize("(11) 98765-0001")).isEqualTo("+5511987650001");
        assertThat(PixKey.normalize("+55 (11) 98765-0001")).isEqualTo("+5511987650001");
        assertThat(PixKey.normalize("55 11 98765-0001")).isEqualTo("+5511987650001");
        assertThat(PixKey.normalize("+5511987650001")).isEqualTo("+5511987650001");
        assertThat(PixKey.normalize("11 3456-7890")).isEqualTo("+551134567890");
        assertThat(PixKey.normalize("3F1C2B4E-8A6D-4E0F-9B7A-2C5D8E1F4A60")).isEqualTo("3f1c2b4e-8a6d-4e0f-9b7a-2c5d8e1f4a60");
        assertThat(PixKey.normalize(" Ana.Lima@Example.com")).isEqualTo("ana.lima@example.com");
    }

    @Test
    void leavesAnythingElseTrimmedButOtherwiseAlone() {
        assertThat(PixKey.normalize(" Some-Key ")).isEqualTo("Some-Key");
        assertThat(PixKey.normalize("12-34")).isEqualTo("12-34");
    }
}
