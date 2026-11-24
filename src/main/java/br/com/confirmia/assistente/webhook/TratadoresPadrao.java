package br.com.confirmia.assistente.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * Implementações padrão: só registram em DEBUG. No PESSOAL o tratador é o {@link TratadorDoPessoal} (spec 08); o padrão da
 * spec 03 do ATENDIMENTO deu lugar ao {@code atendimento/ProcessadorDoModulo} (spec 12a) e sobrou só no PESSOAL. Os ganchos da spec 10 (cérebro, serviço e
 * transcrição) não têm mais padrão aqui: são {@code RespostaComLlm}, {@code EncaminhamentoHttp} e {@link TranscritorHttp}; os
 * doubles dos testes entram como {@code @Primary}.
 */
@Configuration
class TratadoresPadrao {

	private static final Logger log = LoggerFactory.getLogger(TratadoresPadrao.class);

	@Bean
	@Conditional(SoNoPerfil.Atendimento.class)
	TratadorDeMensagem tratadorDeMensagem() {
		return m -> log.debug("Mensagem {} da conversa {} entregue (sem tratador nesta versão)", m.waMsgId(), m.conversaId());
	}

	/** No ATENDIMENTO o processador é o do módulo (spec 12a, D9); este só existe no PESSOAL, onde nunca é chamado. */
	@Bean
	@Conditional(SoNoPerfil.Pessoal.class)
	ProcessadorDoAtendimento processadorDoAtendimento() {
		return m -> log.debug("Mensagem {} do número {} entregue ao atendimento (sem módulo nesta versão)", m.waMsgId(), m.numeroId());
	}
}
