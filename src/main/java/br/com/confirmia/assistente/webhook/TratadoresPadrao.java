package br.com.confirmia.assistente.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.nucleo.SoNoPerfil;

/**
 * Implementações padrão: só registram em DEBUG. No PESSOAL o tratador é o {@link TratadorDoPessoal} (spec 08); o padrão da
 * spec 03 sobrou só no ATENDIMENTO, onde o módulo do atendimento ainda não existe. Os ganchos da spec 10 (serviço e
 * transcrição) têm padrão aqui; os doubles dos testes entram como {@code @Primary}.
 */
@Configuration
class TratadoresPadrao {

	private static final Logger log = LoggerFactory.getLogger(TratadoresPadrao.class);

	@Bean
	@Conditional(SoNoPerfil.Atendimento.class)
	TratadorDeMensagem tratadorDeMensagem() {
		return m -> log.debug("Mensagem {} da conversa {} entregue (sem tratador nesta versão)", m.waMsgId(), m.conversaId());
	}

	@Bean
	ProcessadorDoAtendimento processadorDoAtendimento() {
		return m -> log.debug("Mensagem {} do número {} entregue ao atendimento (sem módulo nesta versão)", m.waMsgId(), m.numeroId());
	}

	@Bean
	EncaminhamentoAoServico encaminhamentoAoServico() {
		return (contexto, entrada) -> log.debug("Mensagem {} da conversa {} chegou ao serviço (sem encaminhamento nesta versão)",
				entrada.mensagemId(), entrada.jid());
	}

	@Bean
	Transcritor transcritor() {
		return audio -> {
			throw new TranscricaoIndisponivel();
		};
	}
}
