package br.com.confirmia.assistente.atendimento.agenda;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.BloqueiosDeContato;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.atendimento.HashDaSupressao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Quem não recebe a confirmação nem o lembrete (AG5, DG5.6): o contato bloqueado, o que a IA não responde (lista do número), o que pediu para não receber mensagem ("sem interesse", a
 * supressão da retomada) e a conversa silenciada. Devolve o motivo em código (que vai para {@code agenda_envio.motivo}); nunca o telefone nem o jid.
 */
@Component
@NoPerfilAtendimento
class ElegibilidadeDoContato {

	static final String BLOQUEADO = "bloqueado";
	static final String IA_DESLIGADA = "ia_desligada";
	static final String SEM_INTERESSE = "sem_interesse";
	static final String SILENCIADA = "silenciada";

	private final BloqueiosDeContato bloqueios;
	private final HashDaSupressao supressao;
	private final EstadoDaConversa estado;
	private final JdbcClient jdbc;

	ElegibilidadeDoContato(BloqueiosDeContato bloqueios, HashDaSupressao supressao, EstadoDaConversa estado, JdbcClient jdbc) {
		this.bloqueios = bloqueios;
		this.supressao = supressao;
		this.estado = estado;
		this.jdbc = jdbc;
	}

	/** O motivo de não escrever ao contato {@code jid} do número, ou vazio se pode. Vale para um jid ou um telefone ({@code 5531...}, com ou sem o nono dígito). */
	Optional<String> motivoDoContato(long numeroId, String jid) {
		if (bloqueios.bloqueado(numeroId, jid)) {
			return Optional.of(BLOQUEADO);
		}
		if (bloqueios.ignorado(numeroId, jid)) {
			return Optional.of(IA_DESLIGADA);
		}
		var marcas = jdbc.sql("SELECT jid FROM contato_sem_retomada WHERE numero_id = ?").param(numeroId).query(String.class).set();
		if (!marcas.isEmpty() && supressao.suprimido(ContextoDoCliente.exigir().valor(), jid, marcas)) {
			return Optional.of(SEM_INTERESSE);
		}
		return Optional.empty();
	}

	/** O mesmo, para uma conversa que já existe: além do contato, a conversa silenciada (o contato foi bloqueado depois). */
	Optional<String> motivoDaConversa(long numeroId, long conversaId, String jid) {
		Optional<String> doContato = motivoDoContato(numeroId, jid);
		if (doContato.isPresent()) {
			return doContato;
		}
		var linha = estado.linha(conversaId);
		return linha != null && "silenciada".equals(linha.estado()) ? Optional.of(SILENCIADA) : Optional.empty();
	}
}
