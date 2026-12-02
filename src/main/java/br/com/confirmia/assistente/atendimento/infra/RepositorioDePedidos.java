package br.com.confirmia.assistente.atendimento.infra;

import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;

import static br.com.confirmia.assistente.atendimento.Agendador.CHAVE_VIVO;
import static br.com.confirmia.assistente.atendimento.Agendador.ENVIANDO;

/**
 * O SQL do agendador: {@code atendimento_pedido}, as colunas de agendamento de {@code atendimento_conversa}, o batimento em
 * {@code meta} e as leituras e gravações de {@code mensagem} do envio. Um método por consulta, com o texto do SQL e a ordem dos
 * parâmetros de sempre. Nenhum método abre transação: quem chama decide (cada trecho que o agendador executa é uma transação, e
 * nenhuma conexão fica presa durante HTTP). Toda consulta é de uma conversa ({@code conversa_id}) ou de um pedido, nunca por
 * {@code jid} sozinho (garantia 3).
 */
@Component
@NoPerfilAtendimento
public class RepositorioDePedidos {

	/** Recibos do gateway que transferem sem mensagem ao cliente: o pedido respondido com eles não é refeito na subida. */
	private static final String NAO_ASSOCIADO = "NAO_ASSOCIADO";
	private static final String FALHA_CADASTRO = "FALHA_CADASTRO";

	/** O pedido em aberto na subida. */
	public record Aberto(long id, long conversaId, String modo, String iniciadoEm) {
	}

	/** O pedido real respondido que não chegou ao envio. */
	public record Pendente(long id, long conversaId, String concluidoEm, String acao, String motivo, @Nullable Long ultimaMsgClienteId, long numeroId) {
	}

	/** O resumo do pré-agendamento guardado com o pedido (a recuperação na subida o aplica). */
	public record ResumoDoPedido(long pedidoId, long numeroId, @Nullable Long ultimaMsgClienteId, String json) {
	}

	/** A conversa com a transferência que estava saindo quando o processo caiu. */
	public record Marcado(long conversaId, String motivo) {
	}

	/** A conversa com {@code responder_em} marcado. */
	public record Agendada(long conversaId, long numeroId, String responderEm) {
	}

	/** A conversa vencida que o ciclo transforma em tarefa. */
	public record Vencida(long conversaId, long numeroId, String jid) {
	}

	/** O número e o jid da conversa. */
	public record DaConversa(long numeroId, String jid) {
	}

	/** A última mensagem do cliente que o pedido responde (pode ser nula na coluna). */
	public record UltimaDoPedido(@Nullable Long id) {
	}

	private final JdbcClient jdbc;

	public RepositorioDePedidos(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static @Nullable Long longOuNulo(java.sql.ResultSet rs, String coluna) throws java.sql.SQLException {
		long v = rs.getLong(coluna);
		return rs.wasNull() ? null : v;
	}

	// --- batimento ---

	public void gravarBatimento(String em) {
		jdbc.sql("INSERT INTO meta (chave, valor) VALUES (?, ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor")
				.params(CHAVE_VIVO, em).update();
	}

	@Nullable
	public String batimento() {
		return jdbc.sql("SELECT valor FROM meta WHERE chave = ?").param(CHAVE_VIVO).query(String.class).optional().orElse(null);
	}

	// --- recuperação na subida ---

	public void concluirComoInterrompido(long pedidoDbId, String momento) {
		jdbc.sql("UPDATE atendimento_pedido SET concluido_em = ?, erro = 'interrompido' WHERE id = ? AND concluido_em IS NULL")
				.params(momento, pedidoDbId).update();
	}

	public void reagendar(long conversaId, String momento) {
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?, atualizado_em = ? WHERE conversa_id = ? "
				+ "AND responder_em IS NULL").params(momento, momento, conversaId).update();
	}

	public boolean ultimaEDoCliente(long conversaId) {
		String papel = jdbc.sql("SELECT papel FROM mensagem WHERE conversa_id = ? ORDER BY id DESC LIMIT 1").param(conversaId)
				.query(String.class).optional().orElse(null);
		return "user".equals(papel);
	}

	public int marcarInterrompidosNoEnvio() {
		return jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'interrompido_no_envio' "
				+ "WHERE modo = 'real' AND descartada_motivo = ?").param(ENVIANDO).update();
	}

	public List<Pendente> respondidosSemEnvio() {
		return jdbc.sql("SELECT p.id, p.conversa_id, p.concluido_em, p.acao, p.motivo, p.ultima_msg_cliente_id, "
				+ "c.numero_id FROM atendimento_pedido p JOIN conversa c ON c.id = p.conversa_id WHERE p.modo = 'real' "
				+ "AND p.concluido_em IS NOT NULL AND p.acao IN ('responder', 'transferir') AND p.enviadas = 0 "
				+ "AND p.descartada_motivo IS NULL AND coalesce(p.gateway_status, '') NOT IN (?, ?)")
				.params(NAO_ASSOCIADO, FALHA_CADASTRO)
				.query((rs, i) -> new Pendente(rs.getLong("id"), rs.getLong("conversa_id"), rs.getString("concluido_em"),
						rs.getString("acao"), rs.getString("motivo"), longOuNulo(rs, "ultima_msg_cliente_id"), rs.getLong("numero_id")))
				.list();
	}

	public void descartarComoInterrompido(long pedidoDbId) {
		jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'interrompido' WHERE id = ?").param(pedidoDbId).update();
	}

	/** O resumo do pedido {@code pedidoId}, se a decisão trouxe um. */
	public Optional<ResumoDoPedido> resumoDoPedido(long pedidoId) {
		return jdbc.sql(SQL_RESUMO + "p.id = ?").param(pedidoId).query(RepositorioDePedidos::resumo).optional();
	}

	/** O resumo da transferência da conversa que estava saindo (marca "enviando") quando o processo caiu, se a decisão trouxe um. */
	public Optional<ResumoDoPedido> resumoDaTransferenciaEmEnvio(long conversaId) {
		return jdbc.sql(SQL_RESUMO + "p.conversa_id = ? AND p.modo = 'real' AND p.acao = 'transferir' AND p.descartada_motivo = ? ORDER BY p.id DESC LIMIT 1")
				.params(conversaId, ENVIANDO).query(RepositorioDePedidos::resumo).optional();
	}

	private static final String SQL_RESUMO = "SELECT p.id, p.ultima_msg_cliente_id, p.proximo_passo_json, c.numero_id FROM atendimento_pedido p "
			+ "JOIN conversa c ON c.id = p.conversa_id WHERE p.proximo_passo_json IS NOT NULL AND ";

	private static ResumoDoPedido resumo(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
		return new ResumoDoPedido(rs.getLong("id"), rs.getLong("numero_id"), longOuNulo(rs, "ultima_msg_cliente_id"), rs.getString("proximo_passo_json"));
	}

	public List<Marcado> transferenciasPedidasEmEnvio() {
		return jdbc.sql("SELECT conversa_id, motivo FROM atendimento_pedido WHERE modo = 'real' AND acao = 'transferir' "
				+ "AND descartada_motivo = ?").param(ENVIANDO)
				.query((rs, i) -> new Marcado(rs.getLong("conversa_id"), rs.getString("motivo"))).list();
	}

	public List<Marcado> automaticasEmEnvio(String prefixoDaMarca) {
		return jdbc.sql("SELECT conversa_id, motivo_transferencia FROM atendimento_conversa WHERE motivo_transferencia ILIKE ?")
				.param(prefixoDaMarca + "%")
				.query((rs, i) -> new Marcado(rs.getLong("conversa_id"), rs.getString("motivo_transferencia"))).list();
	}

	public void marcarAutomatica(long conversaId, String marca) {
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = ? WHERE conversa_id = ?").params(marca, conversaId).update();
	}

	public void desmarcarAutomatica(long conversaId, String marca, @Nullable String anterior) {
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = ? WHERE conversa_id = ? AND motivo_transferencia = ?")
				.params(anterior, conversaId, marca).update();
	}

	public List<Agendada> agendadas() {
		return jdbc.sql("SELECT a.conversa_id, c.numero_id, a.responder_em FROM atendimento_conversa a "
				+ "JOIN conversa c ON c.id = a.conversa_id WHERE a.responder_em IS NOT NULL")
				.query((rs, i) -> new Agendada(rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("responder_em"))).list();
	}

	public void descartarAgendada(long conversaId, String momento) {
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL, atualizado_em = ? WHERE conversa_id = ?")
				.params(momento, conversaId).update();
	}

	public List<Aberto> emAberto() {
		return jdbc.sql("SELECT id, conversa_id, modo, iniciado_em FROM atendimento_pedido WHERE concluido_em IS NULL")
				.query((rs, i) -> new Aberto(rs.getLong("id"), rs.getLong("conversa_id"), rs.getString("modo"), rs.getString("iniciado_em")))
				.list();
	}

	// --- passo 1 ---

	public void iniciarGeracao(long conversaId, String momento) {
		jdbc.sql("UPDATE atendimento_conversa SET geracao_iniciada_em = ?, atualizado_em = ? WHERE conversa_id = ?")
				.params(momento, momento, conversaId).update();
	}

	public long abrir(String pedidoId, long conversaId, String modo, long ultima, long novasId, String momento, String provedor,
			String transporte) {
		return jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, "
				+ "iniciado_em, provedor, transporte) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(pedidoId, conversaId, modo, ultima, novasId, momento, provedor, transporte).query(Long.class).single();
	}

	/** Já pedido para esta mesma mensagem (inclusive se falhou): o interrompido não conta. */
	public boolean jaPedidoNaSombra(long conversaId, long ultima) {
		return jdbc.sql("SELECT 1 FROM atendimento_pedido WHERE conversa_id = ? AND modo = 'sombra' "
				+ "AND ultima_msg_cliente_id = ? AND concluido_em IS NOT NULL AND coalesce(erro, '') != 'interrompido'")
				.params(conversaId, ultima).query(Integer.class).optional().isPresent();
	}

	@Nullable
	public DaConversa daConversa(long conversaId) {
		return jdbc.sql("SELECT numero_id, jid FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new DaConversa(rs.getLong("numero_id"), rs.getString("jid"))).optional().orElse(null);
	}

	public void zerarResponderEm(long conversaId, String momento) {
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL, atualizado_em = ? WHERE conversa_id = ?")
				.params(momento, conversaId).update();
	}

	/** false se o pedido não está mais em aberto (a conversa foi apagada). */
	public boolean concluir(long pedidoDbId, Resultado r, String concluidoEm, @Nullable String mensagensJson) {
		int linhas = jdbc.sql("UPDATE atendimento_pedido SET concluido_em = ?, duracao_ms = ?, http_status = ?, acao = ?, "
				+ "mensagens_json = ?, motivo = ?, mensagem_cliente = ?, erro = ?, gateway_mensagem_id = ?, gateway_status = ?, "
				+ "aceito_em = ?, retorno_em = ? WHERE id = ? AND concluido_em IS NULL")
				.params(concluidoEm, r.duracaoMs(), r.httpStatus(), r.acao(), mensagensJson, r.motivo(), r.mensagemCliente(), r.erro(),
						r.gatewayMensagemId(), r.gatewayStatus(), r.aceitoEm(), r.retornoEm(), pedidoDbId)
				.update();
		var resumo = r.proximoPasso();
		if (linhas != 0 && resumo != null) {
			jdbc.sql("UPDATE atendimento_pedido SET proximo_passo_json = ? WHERE id = ?")
					.params(JsonDoPythonLido.dumps(resumo.comoMapa(), false), pedidoDbId).update();
		}
		return linhas != 0;
	}

	// --- conferências e envio ---

	public boolean existeMensagemDoAtendenteDepoisDe(long conversaId, long depoisDe) {
		return jdbc.sql("SELECT 1 FROM mensagem WHERE conversa_id = ? AND papel = 'atendente' AND id > ? LIMIT 1")
				.params(conversaId, depoisDe).query(Integer.class).optional().isPresent();
	}

	public boolean existeMensagemDoClienteDepoisDe(long conversaId, long depoisDe) {
		return jdbc.sql("SELECT 1 FROM mensagem WHERE conversa_id = ? AND papel = 'user' AND id > ? LIMIT 1")
				.params(conversaId, depoisDe).query(Integer.class).optional().isPresent();
	}

	public void marcar(long pedidoDbId, int enviadas, @Nullable String descartadaMotivo) {
		jdbc.sql("UPDATE atendimento_pedido SET enviadas = ?, descartada_motivo = ? WHERE id = ?")
				.params(enviadas, descartadaMotivo, pedidoDbId).update();
	}

	/** Vazio se o pedido não existe mais (a conversa foi apagada); o id dentro dele pode ser nulo. */
	public Optional<UltimaDoPedido> ultimaDoPedido(long pedidoDbId) {
		return jdbc.sql("SELECT ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?").param(pedidoDbId)
				.query((rs, i) -> new UltimaDoPedido(longOuNulo(rs, "ultima_msg_cliente_id"))).optional();
	}

	public void gravarMensagemDaIa(long conversaId, String texto, String momento, @Nullable String waMsgId, Long pedidoDbId) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, autor_jid, autor_nome, conteudo, criado_em, wa_msg_id, pedido_id) "
				+ "VALUES (?, (SELECT jid FROM conversa WHERE id = ?), 'assistant', NULL, NULL, ?, ?, ?, ?)")
				.params(conversaId, conversaId, texto, momento, waMsgId == null || waMsgId.isEmpty() ? null : waMsgId, pedidoDbId).update();
	}

	public void registrarUltimaIa(long conversaId, String momento) {
		jdbc.sql("UPDATE atendimento_conversa SET ultima_ia_em = ?, atualizado_em = ? WHERE conversa_id = ?")
				.params(momento, momento, conversaId).update();
	}

	public void registrarUltimaMensagem(long conversaId, String momento) {
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = ? WHERE id = ?").params(momento, conversaId).update();
	}

	// --- ciclo ---

	public List<Vencida> vencidas(String agora, int limite) {
		return jdbc.sql("SELECT a.conversa_id, c.numero_id, c.jid FROM atendimento_conversa a "
				+ "JOIN conversa c ON c.id = a.conversa_id WHERE a.responder_em IS NOT NULL AND a.responder_em <= ? AND NOT EXISTS "
				+ "(SELECT 1 FROM atendimento_pedido p WHERE p.conversa_id = a.conversa_id AND p.concluido_em IS NULL) "
				+ "ORDER BY a.responder_em, a.conversa_id LIMIT ?")
				.params(agora, limite).query((rs, i) -> new Vencida(rs.getLong("conversa_id"), rs.getLong("numero_id"), rs.getString("jid")))
				.list();
	}

	/** O número da conversa (a recuperação da agenda precisa dele para enviar). */
	public long numeroDaConversa(long conversaId) {
		return jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversaId).query(Long.class).optional().orElse(0L);
	}
}
