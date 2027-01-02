package br.com.confirmia.assistente.atendimento.retomada;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.HashDaSupressao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

/**
 * O SQL da retomada (VR). Tudo roda no cliente do contexto (o RLS filtra; nada aqui lê por {@code jid} sozinho: a conversa é sempre a do número).
 * As datas entram e saem como a hora local da instalação em texto ({@link TempoDaRetomada}).
 */
@Component
@NoPerfilAtendimento
class RepositorioDaRetomada {

	/** Uma conversa que pode estar na sequência: a última mensagem da clínica que não foi retomada e a última do contato. */
	record Candidata(long conversaId, String jid, String inicioDaSequencia, String ultimoContato) {
	}

	/** O que a retomada precisa saber do número (lido aqui para não depender do módulo de números). */
	record NumeroDaRetomada(long id, String instancia, String status, boolean ativo) {
	}

	/**
	 * Fora da "última mensagem da clínica" que abre a sequência: as retomadas (a reserva aponta para a mensagem por {@code mensagem_id}, que existe mesmo
	 * quando a Evolution não devolve o {@code key.id}) e as do envio em massa (a retomada nunca persegue envio em massa, decisão anti-ban).
	 */
	private static final String SEM_RETOMADA_E_ENVIO_EM_MASSA = "AND NOT EXISTS (SELECT 1 FROM retomada_envio r WHERE r.conversa_id = c.id AND r.mensagem_id = m.id) "
			+ "AND NOT EXISTS (SELECT 1 FROM atendimento_envio_item i WHERE i.mensagem_id = m.id)";

	private static final String ESTADOS_QUE_CONTAM = "('enviando', 'enviada', 'incerta')";

	private final JdbcClient jdbc;
	private final HashDaSupressao supressao;
	private final ContatosIgnorados ignorados;

	RepositorioDaRetomada(JdbcClient jdbc, HashDaSupressao supressao, ContatosIgnorados ignorados) {
		this.ignorados = ignorados;
		this.jdbc = jdbc;
		this.supressao = supressao;
	}

	@Nullable
	NumeroDaRetomada numero(long numeroId) {
		return jdbc.sql("SELECT id, instancia, status, ativo FROM numero WHERE id = ?").param(numeroId)
				.query((rs, i) -> new NumeroDaRetomada(rs.getLong("id"), rs.getString("instancia"), rs.getString("status"), rs.getBoolean("ativo")))
				.optional().orElse(null);
	}

	// --- configuração ---

	/** A config do número; sem linha, a padrão (retomada desligada). */
	ConfigDaRetomada config(long numeroId) {
		return jdbc.sql("SELECT ligada, tentativas_json, janela_inicio, janela_fim, dias_semana_json, proximo_envio_em, falhas_seguidas, pausada_por, "
				+ "pausada_em, ligada_em, liberada_em, atualizado_em FROM retomada_config WHERE numero_id = ?").param(numeroId)
				.query((rs, i) -> new ConfigDaRetomada(rs.getBoolean("ligada"),
						tentativas(rs.getString("tentativas_json")), rs.getString("janela_inicio"), rs.getString("janela_fim"),
						dias(rs.getString("dias_semana_json")), rs.getString("proximo_envio_em"), rs.getInt("falhas_seguidas"),
						rs.getString("pausada_por"), rs.getString("pausada_em"), rs.getString("ligada_em"), rs.getString("liberada_em"),
						rs.getString("atualizado_em")))
				.optional().orElseGet(ConfigDaRetomada::padrao);
	}

	private static List<TentativaDaRetomada> tentativas(String json) {
		var lista = new ArrayList<TentativaDaRetomada>();
		if (JsonDoPythonLido.ler(json == null || json.isEmpty() ? "[]" : json) instanceof List<?> itens) {
			for (Object item : itens) {
				if (item instanceof Map<?, ?> mapa && mapa.get("apos_dias") instanceof Number dias && mapa.get("texto") instanceof String texto) {
					lista.add(new TentativaDaRetomada(dias.intValue(), texto));
				}
			}
		}
		return List.copyOf(lista);
	}

	private static List<String> dias(String json) {
		var lista = new ArrayList<String>();
		if (JsonDoPythonLido.ler(json == null || json.isEmpty() ? "[]" : json) instanceof List<?> itens) {
			for (Object item : itens) {
				if (item instanceof String dia) {
					lista.add(dia);
				}
			}
		}
		return List.copyOf(lista);
	}

	/** Grava o que a clínica configura; o que o freio guarda (próximo envio, falhas, pausa) não muda aqui. */
	void gravarConfig(long numeroId, ConfigDaRetomada nova, String agora) {
		var tentativas = new ArrayList<Map<String, Object>>();
		for (TentativaDaRetomada t : nova.tentativas()) {
			var item = new LinkedHashMap<String, Object>();
			item.put("apos_dias", t.aposDias());
			item.put("texto", t.texto());
			tentativas.add(item);
		}
		jdbc.sql("INSERT INTO retomada_config (numero_id, ligada, tentativas_json, janela_inicio, janela_fim, dias_semana_json, atualizado_em, ligada_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(tenant_id, numero_id) DO UPDATE SET ligada = excluded.ligada, "
				// ligada_em: o instante em que a retomada foi ligada (nenhuma tentativa vencida antes dele sai); desligar o apaga
				+ "ligada_em = CASE WHEN NOT excluded.ligada THEN NULL WHEN NOT retomada_config.ligada THEN excluded.ligada_em ELSE retomada_config.ligada_em END, "
				+ "tentativas_json = excluded.tentativas_json, janela_inicio = excluded.janela_inicio, janela_fim = excluded.janela_fim, "
				+ "dias_semana_json = excluded.dias_semana_json, atualizado_em = excluded.atualizado_em")
				.params(java.util.Arrays.asList(numeroId, nova.ligada(), JsonDoPythonLido.dumps(tentativas, true), nova.janelaInicio(), nova.janelaFim(),
						JsonDoPythonLido.dumps(nova.diasDaSemana(), true), agora, nova.ligada() ? agora : null))
				.update();
	}

	/** Os números ativos com a retomada ligada. */
	List<Long> numerosLigados() {
		return jdbc.sql("SELECT r.numero_id FROM retomada_config r JOIN numero n ON n.id = r.numero_id WHERE r.ligada AND n.ativo ORDER BY r.numero_id")
				.query(Long.class).list();
	}

	void agendarProximoEnvio(long numeroId, String quando) {
		jdbc.sql("UPDATE retomada_config SET proximo_envio_em = ? WHERE numero_id = ?").params(quando, numeroId).update();
	}

	/** Pausa o número pelo freio: {@code falhas} é a contagem que levou a isso (fixa o instante em pausada_em, de onde a pausa por falhas se mede: o PUT da config reinicia o atualizado_em). */
	void pausar(long numeroId, int falhas, String agora) {
		jdbc.sql("UPDATE retomada_config SET pausada_por = 'falhas', falhas_seguidas = ?, pausada_em = ? WHERE numero_id = ?")
				.params(falhas, agora, numeroId).update();
	}

	/**
	 * Libera a pausa. {@code liberada_em} (o piso das tentativas que podem sair) só avança depois de uma pausa <b>longa</b> (a que passou de
	 * {@code pausaLongaDesde}): numa pausa curta a regra das 24 h já basta, e o piso pularia as tentativas das outras conversas à toa.
	 */
	void liberar(long numeroId, int falhasRestantes, String agora, String pausaLongaDesde) {
		jdbc.sql("UPDATE retomada_config SET pausada_por = NULL, falhas_seguidas = ?, liberada_em = CASE WHEN pausada_em IS NULL OR pausada_em < ? THEN ? "
				+ "ELSE liberada_em END, pausada_em = NULL WHERE numero_id = ?").params(falhasRestantes, pausaLongaDesde, agora, numeroId).update();
	}

	/** Soma uma falha seguida e devolve a contagem nova. */
	int somarFalha(long numeroId) {
		return jdbc.sql("UPDATE retomada_config SET falhas_seguidas = falhas_seguidas + 1 WHERE numero_id = ? RETURNING falhas_seguidas")
				.param(numeroId).query(Integer.class).optional().orElse(0);
	}

	void zerarFalhas(long numeroId) {
		jdbc.sql("UPDATE retomada_config SET falhas_seguidas = 0 WHERE numero_id = ? AND falhas_seguidas > 0").param(numeroId).update();
	}

	// --- quem pode ser retomado (D2) ---

	/**
	 * As conversas do número em que a retomada cabe: individual do atendimento, em 'ia', cuja última mensagem é da clínica (IA, atendente ou uma
	 * retomada), que o contato escreveu (e há no máximo {@code contatoDesde} dias), sem bloqueio nem marca "sem retomada". A "última mensagem da
	 * clínica" que abre a sequência é a última que <b>não</b> foi uma retomada (cuja {@code wa_msg_id} está em {@code retomada_envio}). Com
	 * {@code conversaId}, só essa (a reconferência sob o lock).
	 */
	List<Candidata> candidatas(long numeroId, @Nullable Long conversaId, String contatoDesde) {
		String sql = "SELECT c.id, c.jid, "
				+ "(SELECT max(m.criado_em) FROM mensagem m WHERE m.conversa_id = c.id AND m.papel IN ('assistant', 'atendente') "
				+ SEM_RETOMADA_E_ENVIO_EM_MASSA
				+ ") AS inicio, "
				+ "(SELECT max(m.criado_em) FROM mensagem m WHERE m.conversa_id = c.id AND m.papel = 'user') AS ultimo_contato "
				+ "FROM conversa c JOIN atendimento_conversa a ON a.conversa_id = c.id "
				+ "WHERE c.numero_id = ? AND c.tipo_jid = 'individual' AND c.autorizada AND c.destino_tipo = 'MODULO' AND c.destino_modulo = 'atendimento' "
				+ "AND a.estado = 'ia' "
				+ "AND (SELECT m.papel FROM mensagem m WHERE m.conversa_id = c.id AND NOT EXISTS (SELECT 1 FROM atendimento_envio_item i WHERE i.mensagem_id = m.id) "
				+ "ORDER BY m.id DESC LIMIT 1) IN ('assistant', 'atendente') "
				+ "AND NOT EXISTS (SELECT 1 FROM bloqueio_contato b WHERE b.numero_id = c.numero_id AND " + ContatosIgnorados.chaveSql("b.jid") + " = "
				+ ContatosIgnorados.chaveSql("c.jid") + ") "
				// Spec G (G3, D7): contato da lista "a IA não responde" não entra em retomada
				+ "AND " + ContatosIgnorados.semIgnorados("c") + " AND " + ignorados.semRestritos("c") + " "
				// D2.7 (VP): com próximo passo pre_agendado ou marcado depois da última mensagem do contato, o objetivo já foi cumprido
				+ "AND NOT EXISTS (SELECT 1 FROM proximo_passo p WHERE p.conversa_id = c.id AND p.situacao IN ('pre_agendado', 'marcado') "
				+ "AND coalesce(p.criado_em >= (SELECT max(m.criado_em) FROM mensagem m WHERE m.conversa_id = c.id AND m.papel = 'user'), true)) "
				+ (conversaId == null ? "" : "AND c.id = ? ") + "ORDER BY c.id";
		var consulta = jdbc.sql(sql).param(numeroId);
		if (conversaId != null) {
			consulta = consulta.param(conversaId);
		}
		// A marca "sem retomada" casa em Java: o valor com HMAC depende do segredo, que não vai ao banco
		var marcas = jdbc.sql("SELECT jid FROM contato_sem_retomada WHERE numero_id = ?").param(numeroId).query(String.class).set();
		long tenant = ContextoDoCliente.exigir().valor();
		return consulta.query((rs, i) -> new Candidata(rs.getLong("id"), rs.getString("jid"), rs.getString("inicio"), rs.getString("ultimo_contato"))).list()
				.stream().filter(c -> !supressao.suprimido(tenant, c.jid(), marcas))
				.filter(c -> c.inicioDaSequencia() != null && c.ultimoContato() != null && c.ultimoContato().compareTo(contatoDesde) >= 0
						&& c.inicioDaSequencia().compareTo(c.ultimoContato()) >= 0)
				.toList();
	}

	/** A maior tentativa já reservada na sequência (qualquer estado: a que falhou não se repete); 0 se nenhuma. */
	int tentativaMaxima(long conversaId, String inicioDaSequencia) {
		return jdbc.sql("SELECT coalesce(max(tentativa), 0) FROM retomada_envio WHERE conversa_id = ? AND inicio_da_sequencia = ?")
				.params(conversaId, inicioDaSequencia).query(Integer.class).single();
	}

	/** As retomadas do contato (as que saíram ou podem ter saído) desde o instante: o teto por contato (D2). */
	int retomadasDoContato(long conversaId, String desde) {
		return jdbc.sql("SELECT count(*) FROM retomada_envio WHERE conversa_id = ? AND reservada_em >= ? AND estado IN " + ESTADOS_QUE_CONTAM)
				.params(conversaId, desde).query(Integer.class).single();
	}

	/** Quando a conversa teve a última retomada reservada (as que contam), ou nulo. */
	@Nullable
	String ultimaRetomadaEm(long conversaId) {
		return jdbc.sql("SELECT max(reservada_em) FROM retomada_envio WHERE conversa_id = ? AND estado IN " + ESTADOS_QUE_CONTAM).param(conversaId)
				.query(String.class).optional().orElse(null);
	}

	/** As retomadas do número reservadas no intervalo (o dia local): o teto por número por dia (D5.2). */
	int retomadasDoNumero(long numeroId, String de, String ate) {
		return jdbc.sql("SELECT count(*) FROM retomada_envio r JOIN conversa c ON c.id = r.conversa_id WHERE c.numero_id = ? AND r.reservada_em >= ? "
				+ "AND r.reservada_em < ? AND r.estado IN " + ESTADOS_QUE_CONTAM).params(numeroId, de, ate).query(Integer.class).single();
	}

	/** A conversa como o módulo a entende, para o envio. */
	@Nullable
	ConversaDoModulo conversa(long conversaId) {
		return jdbc.sql("SELECT id, numero_id, jid, apelido, autorizada, destino_tipo, destino_modulo FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new ConversaDoModulo(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"), rs.getString("apelido"),
						rs.getBoolean("autorizada"), rs.getString("destino_tipo"), rs.getString("destino_modulo")))
				.optional().orElse(null);
	}

	// --- a reserva de cada tentativa (D6) ---

	/** Reserva a tentativa: o id da linha nova, ou 0 se já havia (quem não inseriu não envia). */
	long reservar(long conversaId, String inicioDaSequencia, int tentativa, String agora) {
		return jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) "
				+ "VALUES (?, ?, ?, 'enviando', ?) ON CONFLICT DO NOTHING RETURNING id").params(conversaId, inicioDaSequencia, tentativa, agora)
				.query(Long.class).optional().orElse(0L);
	}

	/** Registra a tentativa como pulada (venceu há mais de 24 h ou antes da ligação ou liberação): sem envio, e a chave única impede que volte. */
	void pular(long conversaId, String inicioDaSequencia, int tentativa, String agora) {
		jdbc.sql(
				"INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em) VALUES (?, ?, ?, 'pulada', ?) ON CONFLICT DO NOTHING")
				.params(conversaId, inicioDaSequencia, tentativa, agora).update();
	}

	/** A mensagem gravada e o id do WhatsApp (se veio), na mesma transação da mensagem (o estado só muda em {@link #concluir}). */
	void gravarMensagem(long id, long mensagemId, @Nullable String waMsgId) {
		jdbc.sql("UPDATE retomada_envio SET mensagem_id = ?, wa_msg_id = ? WHERE id = ? AND estado = 'enviando'")
				.params(java.util.Arrays.asList(mensagemId, waMsgId, id)).update();
	}

	/** Fecha a reserva, só se ainda estava 'enviando'. */
	boolean concluir(long id, String estado, @Nullable String waMsgId, String agora) {
		return jdbc.sql("UPDATE retomada_envio SET estado = ?, wa_msg_id = coalesce(wa_msg_id, ?), enviada_em = coalesce(?, enviada_em) "
				+ "WHERE id = ? AND estado = 'enviando'").params(java.util.Arrays.asList(estado, waMsgId, "enviada".equals(estado) ? agora : null, id)).update()
				> 0;
	}

	/** 'enviando' reservada antes de {@code antes} (ou qualquer uma, com {@code null}): o processo caiu depois da reserva; pode ter saído, nunca se reenvia. */
	int marcarIncertas(@Nullable String antes) {
		if (antes == null) {
			return jdbc.sql("UPDATE retomada_envio SET estado = 'incerta' WHERE estado = 'enviando'").update();
		}
		return jdbc.sql("UPDATE retomada_envio SET estado = 'incerta' WHERE estado = 'enviando' AND reservada_em < ?").param(antes).update();
	}

	// --- resposta do contato e "não quero" (D4, D7) ---

	/** O instante da última retomada que saiu e ainda não foi respondida, desde o limite; nulo se não há. */
	@Nullable
	String retomadaSemResposta(long conversaId, String desde) {
		String quando = jdbc.sql("SELECT coalesce(enviada_em, reservada_em) FROM retomada_envio WHERE conversa_id = ? AND estado IN ('enviada', 'incerta') "
				+ "ORDER BY id DESC LIMIT 1").param(conversaId).query(String.class).optional().orElse(null);
		if (quando == null || quando.compareTo(desde) < 0) {
			return null;
		}
		boolean respondida = jdbc
				.sql("SELECT EXISTS (SELECT 1 FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'retomada_respondida' AND criado_em >= ?)")
				.params(conversaId, quando).query(Boolean.class).single();
		return respondida ? null : quando;
	}

	/** Marca o contato como "sem retomada"; false se já estava. */
	boolean marcarSemRetomada(long numeroId, String jid, String origem, String agora) {
		return jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
				.params(numeroId, jid, origem, agora).update() > 0;
	}

	boolean tirarMarca(long numeroId, String jid) {
		var parametros = new ArrayList<Object>();
		parametros.add(numeroId);
		var formas = supressao.formas(ContextoDoCliente.exigir().valor(), jid);
		parametros.addAll(formas);
		String marcas = String.join(", ", java.util.Collections.nCopies(formas.size(), "?"));
		return jdbc.sql("DELETE FROM contato_sem_retomada WHERE numero_id = ? AND jid IN (" + marcas + ")").params(parametros).update() > 0;
	}

	void evento(long conversaId, String tipo, Map<String, Object> dados, String agora) {
		jdbc.sql("INSERT INTO atendimento_evento (conversa_id, tipo, origem, dados_json, criado_em) VALUES (?, ?, 'sistema', ?, ?)")
				.params(conversaId, tipo, JsonDoPythonLido.dumps(dados, true), agora).update();
	}
}
