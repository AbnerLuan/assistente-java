package br.com.confirmia.assistente.webhook;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.base.config.SoNoPerfil;

/**
 * Os beans do perfil que não os usa, só para a injeção fechar (só registram em DEBUG e nunca são chamados): o PESSOAL não
 * tem {@link ProcessadorDoAtendimento} (é o {@code atendimento/ProcessadorDoModulo}) e o ATENDIMENTO não tem
 * {@link TratadorDeMensagem} (é o {@link TratadorDoPessoal}). Os outros destinos são {@code RespostaComLlm},
 * {@code EncaminhamentoHttp} e {@link TranscritorHttp}; os doubles dos testes entram como {@code @Primary}.
 */
@Configuration
class TratadoresPadrao {

	private static final Logger log = LoggerFactory.getLogger(TratadoresPadrao.class);

	@Bean
	@Conditional(SoNoPerfil.Atendimento.class)
	TratadorDeMensagem tratadorDeMensagem() {
		return m -> log.debug("Mensagem {} da conversa {} entregue (sem tratador nesta versão)", m.waMsgId(), m.conversaId());
	}

	/** No ATENDIMENTO o processador é o do módulo; este só existe no PESSOAL, onde nunca é chamado. */
	@Bean
	@Conditional(SoNoPerfil.Pessoal.class)
	ProcessadorDoAtendimento processadorDoAtendimento() {
		return m -> log.debug("Mensagem {} do número {} entregue ao atendimento (sem módulo nesta versão)", m.waMsgId(), m.numeroId());
	}
}
