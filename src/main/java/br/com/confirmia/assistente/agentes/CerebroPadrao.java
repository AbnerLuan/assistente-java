package br.com.confirmia.assistente.agentes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class CerebroPadrao {

	private static final Logger log = LoggerFactory.getLogger(CerebroPadrao.class);

	@Bean
	CerebroDoAgente cerebroDoAgente() {
		return (contexto, entrada, imagem) -> log.debug("Mensagem {} da conversa {} chegou ao agente (sem cérebro nesta versão)",
				entrada.mensagemId(), entrada.jid());
	}
}
