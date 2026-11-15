package br.com.confirmia.assistente.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Implementações padrão da spec 03: só registram em DEBUG (o tratamento real vem nas próximas fatias). */
@Configuration
class TratadoresPadrao {

	private static final Logger log = LoggerFactory.getLogger(TratadoresPadrao.class);

	@Bean
	TratadorDeMensagem tratadorDeMensagem() {
		return m -> log.debug("Mensagem {} da conversa {} entregue (sem tratador nesta versão)", m.waMsgId(), m.conversaId());
	}

	@Bean
	ProcessadorDoAtendimento processadorDoAtendimento() {
		return m -> log.debug("Mensagem {} do número {} entregue ao atendimento (sem módulo nesta versão)", m.waMsgId(), m.numeroId());
	}
}
