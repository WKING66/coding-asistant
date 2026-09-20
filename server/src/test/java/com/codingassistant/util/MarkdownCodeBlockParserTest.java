package com.codingassistant.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownCodeBlockParserTest {

    private final MarkdownCodeBlockParser parser = new MarkdownCodeBlockParser();

    @Test
    void preservesCodeAndFenceOrderForBackticksTildesAndUnclosedFence() {
        String markdown = """
                text
                ```java extra
                class Main {}
                ```
                ~~~~py
                print("ok")
                ~~~~
                ```javascript
                console.log("tail")""";

        var blocks = parser.parse(markdown);

        assertThat(blocks).hasSize(3);
        assertThat(blocks.get(0).language()).isEqualTo("java");
        assertThat(blocks.get(0).code()).isEqualTo("class Main {}\n");
        assertThat(blocks.get(1).language()).isEqualTo("py");
        assertThat(blocks.get(2).code()).isEqualTo("console.log(\"tail\")");
    }
}
