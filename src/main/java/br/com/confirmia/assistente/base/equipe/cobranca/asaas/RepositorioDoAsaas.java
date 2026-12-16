package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;

/**
 * O SQL do Asaas na camada da equipe (spec A, A2 e A3): a conta e a assinatura ligadas ao Asaas, a cobrança que o Asaas diz e a caixa de entrada do webhook. Não abre camada nem
 * transação: quem chama já está em {@code ContextoDoCliente.naCamadaDaEquipe} e, para gravar, numa transação com a assinatura travada.
 */
@Component
@NoPerfilAtendimento
public class RepositorioDoAsaas {

	/** A conta de cobrança do cliente. */
	public record Conta(String razaoSocial, String documento, String emailCobranca, @Nullable String asaasClienteId) {
	}

	/** O que a cobrança lida do Asaas vira no banco. */
	public record Cobranca(String asaasId, @Nullable String asaasAssinaturaId, long valorCentavos, String forma, @Nullable String estado, String asaasEstado,
			LocalDate vencimento,
			@Nullable OffsetDateTime pagoEm, @Nullable String linkFatura) {
	}

	/** Um evento da caixa de entrada. */
	public record Evento(long id, String asaasEventoId, String tipo, @Nullable String asaasCobrancaId, String estado, @Nullable String corpo, int tentativas,
			OffsetDateTime tentativaEm) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	RepositorioDoAsaas(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	private OffsetDateTime agora() {
		return OffsetDateTime.now(relogio);
	}

	// --- a ligação ---

	public Optional<Conta> conta(long clienteId) {
		return jdbc.sql("SELECT razao_social, documento, email_cobranca, asaas_cliente_id FROM equipe.conta WHERE cliente_id = ?").param(clienteId)
				.query((rs, i) -> new Conta(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4))).optional();
	}

	public void ligarConta(long clienteId, String asaasClienteId) {
		jdbc.sql("UPDATE equipe.conta SET asaas_cliente_id = ?, atualizado_em = ? WHERE cliente_id = ? AND asaas_cliente_id IS NULL")
				.params(asaasClienteId, agora(), clienteId)
				.update();
	}

	/**
	 * Reserva a ligação da assinatura no Asaas (compare-and-set sobre {@code ligando_desde}): só uma ligação por vez cria cliente e assinatura lá. Falso se outra está em curso (a marca
	 * vale {@code validade}; depois disso um processo que caiu não trava para sempre) ou se a assinatura já está ligada.
	 */
	public boolean reservarLigacao(long assinaturaId, java.time.Duration validade) {
		OffsetDateTime agora = agora();
		return jdbc.sql(
				"UPDATE equipe.assinatura SET ligando_desde = ? WHERE id = ? AND asaas_assinatura_id IS NULL AND (ligando_desde IS NULL OR ligando_desde <= ?)")
				.params(agora, assinaturaId, agora.minus(validade)).update() > 0;
	}

	public void liberarLigacao(long assinaturaId) {
		jdbc.sql("UPDATE equipe.assinatura SET ligando_desde = NULL WHERE id = ?").param(assinaturaId).update();
	}

	/** A cobrança como está guardada (estado, valor e vencimento), para saber se o Asaas mudou algo. */
	public record Guardada(String estado, long valorCentavos, LocalDate vencimento) {
	}

	public Optional<Guardada> guardada(String asaasId) {
		return jdbc.sql("SELECT estado, valor_centavos, vencimento FROM equipe.pagamento WHERE asaas_cobranca_id = ?").param(asaasId)
				.query((rs, i) -> new Guardada(rs.getString(1), rs.getLong(2), rs.getObject(3, LocalDate.class))).optional();
	}

	public void ligarAssinatura(long assinaturaId, String asaasAssinaturaId, String forma, long valorCentavos) {
		int linhas = jdbc.sql(
				"UPDATE equipe.assinatura SET asaas_assinatura_id = ?, forma = ?, valor_no_asaas_centavos = ?, valor_no_asaas_pendente = false, atualizado_em = ? "
						+ "WHERE id = ? AND asaas_assinatura_id IS NULL")
				.params(asaasAssinaturaId, forma, valorCentavos, agora(), assinaturaId).update();
		if (linhas != 1) {
			throw new IllegalStateException("A assinatura " + assinaturaId + " não pôde ser ligada ao Asaas (já ligada por outro pedido)");
		}
	}

	/** O checkout recorrente guardado na assinatura (spec AS, DAS.2): o id no Asaas, o link e a validade. */
	public record Checkout(String id, String link, OffsetDateTime expiraEm) {
	}

	public Optional<Checkout> checkout(long assinaturaId) {
		return jdbc.sql("SELECT asaas_checkout_id, checkout_link, checkout_expira_em FROM equipe.assinatura WHERE id = ? AND asaas_checkout_id IS NOT NULL")
				.param(assinaturaId)
				.query((rs, i) -> new Checkout(rs.getString(1), rs.getString(2), rs.getObject(3, OffsetDateTime.class))).optional();
	}

	/** Guarda o checkout novo; o anterior (se havia outro) passa para a lista dos anteriores, para o pagamento dele ainda ser reconhecido. */
	public void guardarCheckout(long assinaturaId, String checkoutId, String link, OffsetDateTime expiraEm) {
		jdbc.sql("UPDATE equipe.assinatura SET asaas_checkouts_anteriores = CASE WHEN asaas_checkout_id IS NOT NULL AND asaas_checkout_id <> ? "
				+ "THEN coalesce(asaas_checkouts_anteriores, '{}'::text[]) || asaas_checkout_id ELSE asaas_checkouts_anteriores END, "
				+ "asaas_checkout_id = ?, checkout_link = ?, checkout_expira_em = ?, atualizado_em = ? WHERE id = ?")
				.params(checkoutId, checkoutId, link, expiraEm, agora(), assinaturaId).update();
	}

	/** Os checkouts da assinatura: o atual e os anteriores. */
	public List<String> checkoutsDaAssinatura(long assinaturaId) {
		return jdbc.sql(
				"SELECT x FROM equipe.assinatura a, unnest(array_remove(coalesce(a.asaas_checkouts_anteriores, '{}'::text[]) || a.asaas_checkout_id, NULL)) AS x "
						+ "WHERE a.id = ?")
				.param(assinaturaId).query(String.class).list();
	}

	/** A assinatura que guarda este checkout (o {@code checkoutSession} da assinatura que o Asaas criou), o atual ou um anterior. */
	public Optional<Long> assinaturaDoCheckout(String checkoutId) {
		return jdbc.sql("SELECT id FROM equipe.assinatura WHERE asaas_checkout_id = ? OR ? = ANY (asaas_checkouts_anteriores)").params(checkoutId, checkoutId)
				.query(Long.class)
				.optional();
	}

	/** Marca a assinatura do Asaas criada em duplicidade pelo checkout, para o cancelamento lá ser repetido até dar certo. Mantém a primeira se já havia outra. */
	public void marcarDuplicada(long assinaturaId, String asaasAssinaturaId) {
		jdbc.sql("UPDATE equipe.assinatura SET asaas_duplicada_id = coalesce(asaas_duplicada_id, ?) WHERE id = ?").params(asaasAssinaturaId, assinaturaId)
				.update();
	}

	public Optional<String> duplicadaACancelar(long assinaturaId) {
		return jdbc.sql("SELECT asaas_duplicada_id FROM equipe.assinatura WHERE id = ? AND asaas_duplicada_id IS NOT NULL").param(assinaturaId)
				.query(String.class).optional();
	}

	public void duplicadaCancelada(long assinaturaId) {
		jdbc.sql("UPDATE equipe.assinatura SET asaas_duplicada_id = NULL WHERE id = ?").param(assinaturaId).update();
	}

	/** O id da assinatura no Asaas e se ela está cancelada aqui; para a ligação pelo checkout ser idempotente. */
	public Optional<String> idNoAsaas(long assinaturaId) {
		return jdbc.sql("SELECT asaas_assinatura_id FROM equipe.assinatura WHERE id = ? AND asaas_assinatura_id IS NOT NULL").param(assinaturaId)
				.query(String.class)
				.optional();
	}

	public void marcarCancelamentoNoAsaasPendente(long assinaturaId) {
		jdbc.sql("UPDATE equipe.assinatura SET cancelamento_no_asaas_pendente = true WHERE id = ?").param(assinaturaId).update();
	}

	/** As assinaturas com checkout guardado e ainda sem assinatura no Asaas (a conciliação procura a do checkout), não canceladas. */
	public List<Long> comCheckoutPendente() {
		return jdbc.sql(
				"SELECT id FROM equipe.assinatura WHERE asaas_checkout_id IS NOT NULL AND asaas_assinatura_id IS NULL AND estado <> 'cancelada' ORDER BY id")
				.query(Long.class).list();
	}

	/** As assinaturas do anual parcelado já ligadas (com o parcelamento no Asaas), não canceladas. */
	public List<Long> comParcelamento() {
		return jdbc.sql("SELECT id FROM equipe.assinatura WHERE asaas_parcelamento_id IS NOT NULL AND estado <> 'cancelada' ORDER BY id").query(Long.class)
				.list();
	}

	/** Guarda o parcelamento do período (a renovação troca o anterior pelo novo): a forma é cartão. */
	public void guardarParcelamento(long assinaturaId, String parcelamentoId) {
		jdbc.sql("UPDATE equipe.assinatura SET asaas_parcelamento_id = ?, forma = 'cartao', atualizado_em = ? WHERE id = ?")
				.params(parcelamentoId, agora(), assinaturaId).update();
	}

	/** A assinatura do cliente que guarda este parcelamento (o {@code installment} da cobrança), pelo atual. */
	public Optional<Long> assinaturaDoParcelamento(long clienteId, String parcelamentoId) {
		return jdbc.sql("SELECT id FROM equipe.assinatura WHERE asaas_parcelamento_id = ? AND cliente_id = ?").params(parcelamentoId, clienteId)
				.query(Long.class)
				.optional();
	}

	public Optional<String> parcelamentoDaAssinatura(long assinaturaId) {
		return jdbc.sql("SELECT asaas_parcelamento_id FROM equipe.assinatura WHERE id = ? AND asaas_parcelamento_id IS NOT NULL").param(assinaturaId)
				.query(String.class)
				.optional();
	}

	public Optional<Long> clienteDoAsaas(String asaasClienteId) {
		return jdbc.sql("SELECT cliente_id FROM equipe.conta WHERE asaas_cliente_id = ?").param(asaasClienteId).query(Long.class).optional();
	}

	/** A assinatura (id) do cliente que tem este id no Asaas. */
	public Optional<Long> assinaturaDoAsaas(long clienteId, String asaasAssinaturaId) {
		return jdbc.sql("SELECT id FROM equipe.assinatura WHERE asaas_assinatura_id = ? AND cliente_id = ?").params(asaasAssinaturaId, clienteId)
				.query(Long.class).optional();
	}

	public Optional<String> estadoDoPagamento(String asaasId) {
		return jdbc.sql("SELECT estado FROM equipe.pagamento WHERE asaas_cobranca_id = ?").param(asaasId).query(String.class).optional();
	}

	/**
	 * Grava a cobrança como o Asaas a diz agora (D10). Uma cobrança paga por baixa manual não volta a aberta por um status velho do Asaas. Status desconhecido mantém o estado
	 * gravado (ou {@code pendente} se a cobrança é nova).
	 */
	public void gravarCobranca(long assinaturaId, long clienteId, Cobranca c) {
		jdbc.sql(
				"INSERT INTO equipe.pagamento (assinatura_id, cliente_id, asaas_cobranca_id, asaas_assinatura_id, valor_centavos, forma, estado, vencimento, pago_em, link_fatura, "
						+ "asaas_estado, criado_em, atualizado_em) VALUES (?, ?, ?, ?, ?, ?, coalesce(?, 'pendente'), ?, ?, ?, ?, ?, ?) "
						+ "ON CONFLICT (asaas_cobranca_id) DO UPDATE SET valor_centavos = excluded.valor_centavos, forma = excluded.forma, "
						+ "estado = coalesce(?, equipe.pagamento.estado), vencimento = excluded.vencimento, pago_em = excluded.pago_em, "
						+ "link_fatura = coalesce(excluded.link_fatura, equipe.pagamento.link_fatura), asaas_estado = excluded.asaas_estado, "
						+ "asaas_assinatura_id = excluded.asaas_assinatura_id, atualizado_em = excluded.atualizado_em "
						+ "WHERE NOT (equipe.pagamento.forma = 'manual' AND equipe.pagamento.estado = 'pago' AND coalesce(?, 'x') IN ('pendente', 'atrasado'))")
				.params(RepositorioDaCobranca.p(assinaturaId, clienteId, c.asaasId(), c.asaasAssinaturaId(), c.valorCentavos(), c.forma(), c.estado(),
						c.vencimento(),
						c.pagoEm(), c.linkFatura(), c.asaasEstado(), agora(), agora(), c.estado(), c.estado()))
				.update();
	}

	/** A assinatura que guarda a cobrança deste id do Asaas, se já a conhecemos. */
	public Optional<Long> assinaturaDaCobranca(String asaasId) {
		return jdbc.sql("SELECT assinatura_id FROM equipe.pagamento WHERE asaas_cobranca_id = ?").param(asaasId).query(Long.class).optional();
	}

	public void marcarCancelada(String asaasId) {
		jdbc.sql(
				"UPDATE equipe.pagamento SET estado = 'cancelado', asaas_estado = 'DELETED', atualizado_em = ? WHERE asaas_cobranca_id = ? AND NOT (forma = 'manual' AND estado = 'pago')")
				.params(agora(), asaasId).update();
	}

	public void confirmarCartao(long assinaturaId) {
		jdbc.sql("UPDATE equipe.assinatura SET cartao_confirmado_em = ? WHERE id = ? AND cartao_confirmado_em IS NULL").params(agora(), assinaturaId).update();
	}

	/** O id da assinatura no Asaas se o cancelamento dela lá ainda está pendente (a assinatura local já está cancelada). */
	public Optional<String> cancelamentoPendente(long assinaturaId) {
		return jdbc.sql("SELECT asaas_assinatura_id FROM equipe.assinatura WHERE id = ? AND cancelamento_no_asaas_pendente AND asaas_assinatura_id IS NOT NULL")
				.param(assinaturaId)
				.query(String.class).optional();
	}

	public void cancelamentoNoAsaasFeito(long assinaturaId) {
		jdbc.sql("UPDATE equipe.assinatura SET cancelamento_no_asaas_pendente = false WHERE id = ?").param(assinaturaId).update();
	}

	public void valorNoAsaas(long assinaturaId, @Nullable Long centavos, boolean pendente) {
		jdbc.sql("UPDATE equipe.assinatura SET valor_no_asaas_centavos = coalesce(?, valor_no_asaas_centavos), valor_no_asaas_pendente = ? "
				+ "WHERE id = ? AND (?::bigint IS NOT NULL OR valor_no_asaas_pendente <> ?)")
				.params(RepositorioDaCobranca.p(centavos, pendente, assinaturaId, centavos, pendente))
				.update();
	}

	public void valorDaCobranca(long pagamentoId, long centavos) {
		jdbc.sql("UPDATE equipe.pagamento SET valor_centavos = ?, atualizado_em = ? WHERE id = ?").params(centavos, agora(), pagamentoId).update();
	}

	// --- a caixa de entrada do webhook ---

	/** Grava o evento; falso se já havia um com este id (a repetição). {@code estado}: {@code recebido} ou, para o que não usamos, {@code ignorado}. */
	public boolean registrarEvento(String eventoId, String tipo, @Nullable String cobrancaId, String estado, @Nullable String corpo) {
		OffsetDateTime agora = agora();
		return jdbc.sql(
				"INSERT INTO equipe.evento_asaas (asaas_evento_id, tipo, asaas_cobranca_id, estado, corpo, tentativas, tentativa_em, recebido_em, tratado_em) "
						+ "VALUES (?, ?, ?, ?, ?::jsonb, 1, ?, ?, ?) ON CONFLICT (asaas_evento_id) DO NOTHING")
				.params(RepositorioDaCobranca.p(eventoId, tipo, cobrancaId, estado, corpo, agora, agora, "ignorado".equals(estado) ? agora : null)).update()
				> 0;
	}

	private static final String COLUNAS = "id, asaas_evento_id, tipo, asaas_cobranca_id, estado, corpo::text AS corpo, tentativas, tentativa_em";

	private static Evento evento(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new Evento(rs.getLong("id"), rs.getString("asaas_evento_id"), rs.getString("tipo"), rs.getString("asaas_cobranca_id"), rs.getString("estado"),
				rs.getString("corpo"), rs.getInt("tentativas"), rs.getObject("tentativa_em", OffsetDateTime.class));
	}

	public Optional<Evento> evento(String eventoId) {
		return jdbc.sql("SELECT " + COLUNAS + " FROM equipe.evento_asaas WHERE asaas_evento_id = ?").param(eventoId).query((rs, i) -> evento(rs)).optional();
	}

	/**
	 * Toma o evento por compare-and-set (D11): só se ainda está {@code recebido} e a última tentativa é mais velha que o prazo; quem toma conta mais uma tentativa. Vazio se outro
	 * já tomou (ou se o evento não está vencido).
	 */
	public Optional<Evento> tomar(String eventoId, java.time.Duration prazo) {
		OffsetDateTime agora = agora();
		return jdbc.sql(
				"UPDATE equipe.evento_asaas SET tentativas = tentativas + 1, tentativa_em = ? WHERE asaas_evento_id = ? AND estado = 'recebido' AND tentativa_em <= ? "
						+ "RETURNING " + COLUNAS)
				.params(agora, eventoId, agora.minus(prazo)).query((rs, i) -> evento(rs)).optional();
	}

	/** Os ids dos eventos {@code recebido} com a última tentativa mais velha que o prazo, do mais antigo ao mais novo. */
	public List<String> vencidos(java.time.Duration prazo, int limite) {
		return jdbc.sql("SELECT asaas_evento_id FROM equipe.evento_asaas WHERE estado = 'recebido' AND tentativa_em <= ? ORDER BY tentativa_em, id LIMIT ?")
				.params(agora().minus(prazo), limite).query(String.class).list();
	}

	/** Fecha o evento ({@code tratado}, {@code ignorado} ou {@code falhou}) e apaga o corpo; só se ainda está {@code recebido}. */
	public boolean fechar(long id, String estado) {
		return jdbc.sql("UPDATE equipe.evento_asaas SET estado = ?, corpo = NULL, tratado_em = ? WHERE id = ? AND estado = 'recebido'")
				.params(estado, agora(), id).update() > 0;
	}

	/** O expurgo: apaga os eventos com mais de {@code dias} dias; só a tabela técnica, nunca cobrança nem histórico. */
	public int expurgar(int dias) {
		return jdbc.sql("DELETE FROM equipe.evento_asaas WHERE recebido_em < ?").param(agora().minusDays(dias)).update();
	}

	public int contarPorEstado(String estado) {
		return jdbc.sql("SELECT count(*) FROM equipe.evento_asaas WHERE estado = ?").param(estado).query(Integer.class).single();
	}
}
