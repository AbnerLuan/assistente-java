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
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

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
	private final RepositorioDeNumeros numeros;
	private final EnvioPeloPainel envio;
	private final JdbcClient jdbc;

	AvisoAoContatoPeloPainel(ConsultaDoPainel consulta, RepositorioDeNumeros numeros, EnvioPeloPainel envio, JdbcClient jdbc) {
		this.consulta = consulta;
		this.numeros = numeros;
		this.envio = envio;
		this.jdbc = jdbc;
	}

	@Override
	public String avisar(long conversaId, String texto, String chave, @Nullable Long usuarioId) {
		try {
			ConversaDoModulo conversa = consulta.conversaParaEnvio(conversaId);
			Numero numero = conversa == null ? null : numeros.achar(conversa.numeroId()).orElse(null);
			if (conversa == null || numero == null) {
				return FALHOU;
			}
			var resultado = envio.enviarPeloPainel(conversa, numero, texto, chave, usuarioId, login(usuarioId));
			return "incerto".equals(resultado.estado()) ? INCERTO : ENVIADO;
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

	private String login(@Nullable Long usuarioId) {
		if (usuarioId == null) {
			return Sessao.LOGIN_MASTER;
		}
		return jdbc.sql("SELECT login FROM painel_usuario WHERE id = ?").param(usuarioId).query(String.class).optional().orElse(Sessao.LOGIN_MASTER);
	}
}
