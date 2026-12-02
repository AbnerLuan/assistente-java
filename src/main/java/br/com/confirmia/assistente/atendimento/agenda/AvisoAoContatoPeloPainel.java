package br.com.confirmia.assistente.atendimento.agenda;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AvisoAoContatoDaAgenda;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.painel.EnvioPeloPainel;
import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.seguranca.Sessao;

/**
 * O "avisar o contato" do cancelamento (spec AG3, DAG3.11): o mesmo caminho do envio manual do painel ({@link EnvioPeloPainel}: lock da conversa, {@code mensagem_enviada} gravada antes de soltar,
 * idempotente pela chave, o usuário do painel como autor). Roda fora da transação do cancelamento e fora do caminho de processamento de mensagem. Falha de envio nunca sobe: o cancelamento já valeu e
 * a tela diz o desfecho. O texto e a resposta da Evolution não vão a log.
 */
@Component
@NoPerfilAtendimento
class AvisoAoContatoPeloPainel implements AvisoAoContatoDaAgenda {

	private static final Logger LOG = LoggerFactory.getLogger(AvisoAoContatoPeloPainel.class);

	private final ConsultaDoPainel consulta;
	private final EnvioPeloPainel envio;
	private final JdbcClient jdbc;

	AvisoAoContatoPeloPainel(ConsultaDoPainel consulta, EnvioPeloPainel envio, JdbcClient jdbc) {
		this.consulta = consulta;
		this.envio = envio;
		this.jdbc = jdbc;
	}

	@Override
	public String avisar(long conversaId, String texto, String chave, @Nullable Long usuarioId) {
		try {
			ConversaDoModulo conversa = consulta.conversaParaEnvio(conversaId);
			if (conversa == null) {
				return FALHOU;
			}
			var resultado = envio.enviarPeloPainel(conversa, texto, chave, usuarioId, login(usuarioId));
			return desfecho(resultado.estado(), chave);
		}
		catch (EnvioNaConversa.Recusa recusa) {
			LOG.warn("aviso do cancelamento não enviado: {}", recusa.codigo());
			return FALHOU;
		}
		catch (RuntimeException falha) {
			LOG.warn("aviso do cancelamento falhou: {}", falha.getClass().getSimpleName());
			return FALHOU;
		}
	}

	/**
	 * Só o envio confirmado vira {@code enviado}: o estado da reserva é "enviado" e a Evolution devolveu o {@code key.id}. Um 2xx sem {@code key.id} (corpo que não é JSON, key vazio) o envio do painel
	 * também grava como enviado, sem a chave da mensagem: aqui isso é {@code incerto}, porque não se sabe se saiu. Qualquer outro estado também é {@code incerto}.
	 */
	private String desfecho(String estado, String chave) {
		if (!"enviado".equals(estado)) {
			return INCERTO;
		}
		String waMsgId = jdbc.sql("SELECT wa_msg_id FROM atendimento_envio_painel WHERE chave = ?").param(chave).query(String.class).optional().orElse(null);
		return waMsgId == null || waMsgId.isBlank() ? INCERTO : ENVIADO;
	}

	private String login(@Nullable Long usuarioId) {
		if (usuarioId == null) {
			return Sessao.LOGIN_MASTER;
		}
		return jdbc.sql("SELECT login FROM painel_usuario WHERE id = ?").param(usuarioId).query(String.class).optional().orElse(Sessao.LOGIN_MASTER);
	}
}
