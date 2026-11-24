package br.com.confirmia.assistente.base.json;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.core.json.JsonWriteFeature;

/**
 * Os caracteres de controle sem escape curto saem em hexa minúsculo ({@code \u001f}), como o {@code json.dumps} do Python (D7 da
 * spec 15). O Jackson 3 escreve maiúsculo por padrão.
 */
@Configuration
class JsonEmHexaMinusculo {

	@Bean
	JsonMapperBuilderCustomizer hexaMinusculoDoPython() {
		return builder -> builder.disable(JsonWriteFeature.WRITE_HEX_UPPER_CASE);
	}
}
