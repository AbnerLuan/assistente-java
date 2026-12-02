package br.com.confirmia.assistente.atendimento.agenda;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.BloqueiosDeContato;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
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
		if (!marcas.isEmpty() && semInteresse(jid, marcas)) {
			return Optional.of(SEM_INTERESSE);
		}
		return Optional.empty();
	}

	/**
	 * O contato pediu para não receber? A marca é o jid como a retomada o gravou (em claro, ou o hash dele depois da exclusão por titular), e o contato vem como jid ou como telefone cru, com ou sem o
	 * nono dígito: vale a mesma forma comparável do {@link ContatosIgnorados#chaveSql}. As marcas em claro comparam pela chave; as de hash, pelo hash de cada forma do jid.
	 */
	private boolean semInteresse(String contato, Set<String> marcas) {
		String chave = chave(contato);
		for (String marca : marcas) {
			if (!marca.startsWith(HashDaSupressao.PREFIXO) && !marca.startsWith(HashDaSupressao.PREFIXO_ANTIGO) && chave(marca).equals(chave)) {
				return true;
			}
		}
		long tenant = ContextoDoCliente.exigir().valor();
		for (String forma : formasDoJid(chave)) {
			if (supressao.suprimido(tenant, forma, marcas)) {
				return true;
			}
		}
		return false;
	}

	/** O mesmo que {@link ContatosIgnorados#chaveSql}: sem o sufixo de pessoa e com o celular brasileiro sem o nono dígito. */
	static String chave(String contato) {
		// \z (fim absoluto), como o $ do PostgreSQL: o $ do Java também casa antes de um \n final
		String sem = contato.replaceFirst("@s\\.whatsapp\\.net\\z", "");
		return sem.replaceFirst("^(55[0-9]{2})9([0-9]{8})\\z", "$1$2");
	}

	/** Os jids que a chave pode ter sido gravada como: com e sem o nono dígito, com o sufixo de pessoa e sem ele. */
	private static List<String> formasDoJid(String chave) {
		var bases = new ArrayList<String>();
		bases.add(chave);
		if (chave.matches("^55[0-9]{10}$")) {
			bases.add(chave.substring(0, 4) + "9" + chave.substring(4));
		}
		var formas = new ArrayList<String>();
		for (String base : bases) {
			formas.add(base + "@s.whatsapp.net");
			formas.add(base);
		}
		return formas;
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
