package br.com.confirmia.assistente.base.json;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

/** Todo {@code Double} das respostas sai com o texto do {@code repr} do Python (D7 da spec 06). */
@Configuration
class JsonDeFloatDoPython {

	@Bean
	JacksonModule moduloDeFloatDoPython() {
		var modulo = new SimpleModule("floatDoPython");
		modulo.addSerializer(Double.class, new SerializadorDeFloat(Double.class));
		modulo.addSerializer(Double.TYPE, new SerializadorDeFloat(Double.TYPE));
		return modulo;
	}

	private static final class SerializadorDeFloat extends StdSerializer<Double> {

		SerializadorDeFloat(Class<?> tipo) {
			super(tipo);
		}

		@Override
		public void serialize(Double valor, JsonGenerator gerador, SerializationContext contexto) {
			if (Double.isFinite(valor)) {
				gerador.writeNumber(ReprDeFloat.repr(valor));
			}
			else {
				gerador.writeNumber(valor);
			}
		}
	}
}
