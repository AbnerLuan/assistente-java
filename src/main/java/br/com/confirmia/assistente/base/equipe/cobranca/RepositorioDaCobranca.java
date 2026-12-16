package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.json.JsonMapper;

/**
 * O SQL da cobrança na camada da equipe (spec A, D12): a assinatura, as condições, as cobranças, os eventos e a ponte para {@code cliente.situacao}. Não abre camada nem transação: quem
 * chama já está em {@code ContextoDoCliente.naCamadaDaEquipe} e, para mudar, numa transação com a assinatura travada ({@link #travar}).
 */
@Component
@NoPerfilAtendimento
public class RepositorioDaCobranca {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** Um plano. */
	public record Plano(long id, String codigo, String nome, boolean ativo) {
	}

	/** Uma versão de preço. */
	public record Versao(long id, long valorCentavos) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	RepositorioDaCobranca(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Os parâmetros de uma consulta, com nulos (o {@code params(Object...)} do JdbcClient não declara que aceita nulo). */
	public static List<@Nullable Object> p(@Nullable Object... valores) {
		return java.util.Arrays.asList(valores);
	}

	OffsetDateTime agora() {
		return OffsetDateTime.now(relogio);
	}

	/** Os fatos da assinatura viva do cliente (ou da última cancelada); nulo sem assinatura. Pela função da V29 (a mesma que o cliente usa para a própria cobrança). */
	public @Nullable FatosDaCobranca fatos(long clienteId) {
		String json = jdbc.sql("SELECT equipe.fatos_da_cobranca(?)::text").param(clienteId).query(String.class).optional().orElse(null);
		return json == null ? null : FatosDaCobranca.ler(JSON.readTree(json), relogio.getZone());
	}

	/** Trava a assinatura viva do cliente (a última, se todas canceladas) e devolve o id; vazio sem assinatura. */
	public Optional<Long> travarDoCliente(long clienteId) {
		return jdbc.sql("SELECT id FROM equipe.assinatura WHERE cliente_id = ? ORDER BY (estado <> 'cancelada') DESC, id DESC LIMIT 1 FOR UPDATE")
				.param(clienteId)
				.query(Long.class).optional();
	}

	/** Trava a assinatura e devolve o cliente dela; vazio se não existe. */
	public Optional<Long> travar(long assinaturaId) {
		return jdbc.sql("SELECT cliente_id FROM equipe.assinatura WHERE id = ? FOR UPDATE").param(assinaturaId).query(Long.class).optional();
	}

	/** A situação do cliente (qualquer uma), ou vazio se ele não existe; a função pública da V11, a mesma da ficha. */
	public Optional<String> situacaoDoCliente(long clienteId) {
		return jdbc.sql("SELECT situacao_do_cliente(?)").param(clienteId).query(String.class).optional();
	}

	public Optional<Plano> plano(String codigo) {
		return jdbc.sql("SELECT id, codigo, nome, ativo FROM equipe.plano WHERE codigo = ?").param(codigo)
				.query((rs, i) -> new Plano(rs.getLong("id"), rs.getString("codigo"), rs.getString("nome"), rs.getBoolean("ativo"))).optional();
	}

	/** A versão vigente do preço: a de maior {@code vigente_desde} até o instante. */
	public Optional<Versao> precoVigente(long planoId, String periodicidade, OffsetDateTime instante) {
		return jdbc.sql("SELECT id, valor_centavos FROM equipe.preco_do_plano WHERE plano_id = ? AND periodicidade = ? AND vigente_desde <= ? "
				+ "ORDER BY vigente_desde DESC LIMIT 1").params(planoId, periodicidade, instante)
				.query((rs, i) -> new Versao(rs.getLong("id"), rs.getLong("valor_centavos"))).optional();
	}

	/** O parcelamento do anual no cartão do plano (V53): as parcelas e o valor de cada uma; vazio se o plano não definiu. */
	public record Parcelamento(int parcelas, long parcelaCentavos) {
	}

	public Optional<Parcelamento> parcelamentoDoPlano(long planoId) {
		return jdbc.sql("SELECT anual_parcelas, anual_parcela_centavos FROM equipe.plano WHERE id = ? AND anual_parcelas IS NOT NULL").param(planoId)
				.query((rs, i) -> new Parcelamento(rs.getInt(1), rs.getLong(2))).optional();
	}

	/** O plano da assinatura. */
	public Optional<Plano> planoDaAssinatura(long assinaturaId) {
		return jdbc.sql("SELECT p.id, p.codigo, p.nome, p.ativo FROM equipe.assinatura a JOIN equipe.plano p ON p.id = a.plano_id WHERE a.id = ?")
				.param(assinaturaId)
				.query((rs, i) -> new Plano(rs.getLong("id"), rs.getString("codigo"), rs.getString("nome"), rs.getBoolean("ativo"))).optional();
	}

	/** Há um checkout do Asaas ainda válido para a assinatura (a pessoa pode estar pagando nele agora). */
	public boolean checkoutVigente(long assinaturaId, OffsetDateTime agora) {
		return jdbc.sql("SELECT 1 FROM equipe.assinatura WHERE id = ? AND asaas_checkout_id IS NOT NULL AND checkout_expira_em > ?").params(assinaturaId, agora)
				.query(Integer.class).optional().isPresent();
	}

	/** Há uma ligação ou criação de checkout no Asaas em curso (a marca {@code ligando_desde} ainda vale {@code janela}). */
	public boolean ligacaoEmCurso(long assinaturaId, OffsetDateTime agora, java.time.Duration janela) {
		return jdbc.sql("SELECT 1 FROM equipe.assinatura WHERE id = ? AND ligando_desde IS NOT NULL AND ligando_desde > ?")
				.params(assinaturaId, agora.minus(janela))
				.query(Integer.class).optional().isPresent();
	}

	/** Troca a periodicidade e a versão de preço; o reajuste pendente era da periodicidade antiga e sai. */
	public void trocarPeriodicidade(long assinaturaId, String periodicidade, long precoId) {
		jdbc.sql("UPDATE equipe.assinatura SET periodicidade = ?, preco_id = ?, reajuste_preco_id = NULL, reajuste_em = NULL, atualizado_em = ? WHERE id = ?")
				.params(periodicidade, precoId, agora(), assinaturaId).update();
	}

	/** Cria a assinatura em {@code teste}; o índice único parcial recusa a segunda viva ({@code DuplicateKeyException}). */
	public long inserirAssinatura(long clienteId, long planoId, String periodicidade, OffsetDateTime testeAte, long precoId) {
		OffsetDateTime agora = agora();
		return jdbc.sql("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, teste_ate, preco_id, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, 'teste', ?, ?, ?, ?) RETURNING id").params(clienteId, planoId, periodicidade, testeAte, precoId, agora, agora)
				.query(Long.class)
				.single();
	}

	/** Grava o que o cálculo decidiu: o estado, quem suspendeu, o espelho da cortesia e o cancelamento. */
	public void gravarApuracao(long assinaturaId, String estado, @Nullable String suspensaPor, boolean cortesia, @Nullable OffsetDateTime canceladaEm,
			@Nullable String cancelamentoMotivo, boolean cancelamentoNoAsaasPendente) {
		jdbc.sql("UPDATE equipe.assinatura SET estado = ?, suspensa_por = ?, cortesia = ?, cancelada_em = coalesce(?, cancelada_em), "
				+ "cancelamento_motivo = coalesce(cancelamento_motivo, ?), cancelamento_no_asaas_pendente = cancelamento_no_asaas_pendente OR ?, atualizado_em = ? WHERE id = ?")
				.params(p(estado, suspensaPor, cortesia, canceladaEm, cancelamentoMotivo, cancelamentoNoAsaasPendente, agora(), assinaturaId)).update();
	}

	/** Mantém o espelho {@code assinatura.cortesia} (a lista do suporte lê sem calcular). */
	public void espelharCortesia(long assinaturaId, boolean cortesia) {
		jdbc.sql("UPDATE equipe.assinatura SET cortesia = ? WHERE id = ? AND cortesia IS DISTINCT FROM ?").params(cortesia, assinaturaId, cortesia).update();
	}

	/** Efetiva o reajuste pendente cujo {@code reajuste_em} chegou: a assinatura passa à versão nova e limpa as duas colunas. Devolve o motivo da versão, ou vazio se não havia nada a efetivar. */
	public Optional<String> efetivarReajuste(long assinaturaId, LocalDate hoje) {
		Optional<String> motivo = jdbc.sql(
				"SELECT p.motivo FROM equipe.assinatura a JOIN equipe.preco_do_plano p ON p.id = a.reajuste_preco_id WHERE a.id = ? AND a.reajuste_em <= ?")
				.params(assinaturaId, hoje).query(String.class).optional();
		if (motivo.isPresent()) {
			jdbc.sql("UPDATE equipe.assinatura SET preco_id = reajuste_preco_id, reajuste_preco_id = NULL, reajuste_em = NULL, atualizado_em = ? WHERE id = ?")
					.params(agora(), assinaturaId).update();
		}
		return motivo;
	}

	public void marcarSuspensaPor(long assinaturaId, @Nullable String suspensaPor) {
		jdbc.sql("UPDATE equipe.assinatura SET suspensa_por = ?, atualizado_em = ? WHERE id = ?").params(p(suspensaPor, agora(), assinaturaId)).update();
	}

	/** Agenda o cancelamento; na assinatura ligada no Asaas marca o cancelamento lá como pendente (DAS.8): quem agenda tenta na hora e a régua repete se falhar. */
	public void agendarCancelamento(long assinaturaId, LocalDate cancelarEm, String motivo) {
		jdbc.sql("UPDATE equipe.assinatura SET cancelar_em = ?, cancelamento_motivo = ?, atualizado_em = ?, "
				+ "cancelamento_no_asaas_pendente = cancelamento_no_asaas_pendente OR asaas_assinatura_id IS NOT NULL WHERE id = ?")
				.params(cancelarEm, motivo, agora(), assinaturaId)
				.update();
	}

	/** A última mudança da marca de conta de teste: o que a equipe disse, quando e quem (nome do membro). */
	public record MarcaDaConta(boolean marcada, String motivo, OffsetDateTime em, @Nullable String por) {
	}

	/**
	 * A marca de conta de teste do cliente (spec X, lote 6); vazio se o cliente não tem ativação (o da instalação) ou não existe. Só na camada da equipe. Trava a linha
	 * ({@code FOR UPDATE}): lida na transação de {@link Cobranca#definirContaDeTeste}, dois pedidos iguais ao mesmo tempo gravam uma só linha do histórico.
	 */
	public Optional<Boolean> contaDeTeste(long clienteId) {
		return jdbc.sql("SELECT conta_de_teste FROM equipe.ativacao WHERE cliente_id = ? FOR UPDATE").param(clienteId).query(Boolean.class).optional();
	}

	/** Os clientes marcados como conta de teste, pelo id. Só na camada da equipe. */
	public List<Long> contasDeTeste() {
		return jdbc.sql("SELECT cliente_id FROM equipe.ativacao WHERE conta_de_teste ORDER BY cliente_id").query(Long.class).list();
	}

	public void gravarContaDeTeste(long clienteId, boolean valor) {
		jdbc.sql("UPDATE equipe.ativacao SET conta_de_teste = ? WHERE cliente_id = ?").params(valor, clienteId).update();
	}

	/** A linha da auditoria da marca (fica na camada da equipe: o cliente nunca a lê). */
	public void registrarMarcaDaConta(long clienteId, boolean marcada, String motivo, long membroId) {
		jdbc.sql("INSERT INTO equipe.historico_da_conta_de_teste (cliente_id, marcada, motivo, membro_id, em) VALUES (?, ?, ?, ?, ?)")
				.params(clienteId, marcada, motivo, membroId, agora()).update();
	}

	public Optional<MarcaDaConta> ultimaMarca(long clienteId) {
		return jdbc.sql(
				"SELECT h.marcada, h.motivo, h.em, m.nome AS por FROM equipe.historico_da_conta_de_teste h LEFT JOIN equipe.membro m ON m.id = h.membro_id "
						+ "WHERE h.cliente_id = ? ORDER BY h.id DESC LIMIT 1")
				.param(clienteId)
				.query((rs, i) -> new MarcaDaConta(rs.getBoolean("marcada"), rs.getString("motivo"), rs.getObject("em", OffsetDateTime.class),
						rs.getString("por")))
				.optional();
	}

	/** {@code ativo -> suspenso} ou {@code suspenso -> ativo}; falso se o cliente não está em {@code de} (pendente, encerrado ou já na outra situação). */
	public boolean mudarSituacao(long clienteId, String de, String para) {
		return Boolean.TRUE.equals(jdbc.sql("SELECT equipe.mudar_situacao_da_cobranca(?, ?, ?)").params(clienteId, de, para).query(Boolean.class).single());
	}

	/** O id do evento gravado. */
	public long registrarEvento(long assinaturaId, long clienteId, String acao, String de, String para, String origem, @Nullable String motivo,
			@Nullable Long membroId) {
		return jdbc.sql("INSERT INTO equipe.evento_da_assinatura (assinatura_id, cliente_id, acao, de, para, origem, motivo, membro_id, em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id").params(p(assinaturaId, clienteId, acao, de, para, origem, motivo, membroId, agora()))
				.query(Long.class)
				.single();
	}

	public boolean temEvento(long assinaturaId, String acao) {
		return jdbc.sql("SELECT 1 FROM equipe.evento_da_assinatura WHERE assinatura_id = ? AND acao = ? LIMIT 1").params(assinaturaId, acao)
				.query(Integer.class)
				.optional().isPresent();
	}

	public long inserirCondicao(long assinaturaId, long clienteId, String tipo, @Nullable Long valor, LocalDate inicio, @Nullable LocalDate fim, String motivo,
			long membroId) {
		return jdbc.sql("INSERT INTO equipe.condicao_comercial (assinatura_id, cliente_id, tipo, valor, inicio, fim, motivo, criado_por, criado_em) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id").params(p(assinaturaId, clienteId, tipo, valor, inicio, fim, motivo, membroId, agora()))
				.query(Long.class)
				.single();
	}

	/** Encerra a condição do cliente; falso se não existe (ou é de outro cliente) ou já está encerrada. */
	public boolean encerrarCondicao(long condicaoId, long clienteId, String motivo, long membroId) {
		return jdbc.sql("UPDATE equipe.condicao_comercial SET encerrada_em = ?, encerrada_por = ?, motivo_do_encerramento = ? "
				+ "WHERE id = ? AND cliente_id = ? AND encerrada_em IS NULL").params(agora(), membroId, motivo, condicaoId, clienteId).update() > 0;
	}

	public boolean condicaoExiste(long condicaoId, long clienteId) {
		return jdbc.sql("SELECT 1 FROM equipe.condicao_comercial WHERE id = ? AND cliente_id = ?").params(condicaoId, clienteId).query(Integer.class).optional()
				.isPresent();
	}

	/** Quantas cortesias foram criadas no intervalo (o "no máximo 3 por mês" só avisa). */
	public int cortesiasCriadas(OffsetDateTime desde, OffsetDateTime ate) {
		return jdbc.sql("SELECT count(*) FROM equipe.condicao_comercial WHERE tipo = 'cortesia' AND criado_em >= ? AND criado_em < ?").params(desde, ate)
				.query(Integer.class).single();
	}

	/** A cobrança em aberto da assinatura com este vencimento, se houver (a baixa manual a quita em vez de duplicar). */
	public Optional<Long> pagamentoEmAberto(long assinaturaId, LocalDate vencimento) {
		return jdbc.sql(
				"SELECT id FROM equipe.pagamento WHERE assinatura_id = ? AND vencimento = ? AND estado IN ('pendente', 'atrasado') ORDER BY id LIMIT 1 FOR UPDATE")
				.params(assinaturaId, vencimento).query(Long.class).optional();
	}

	public void quitarManualmente(long pagamentoId, long valorCentavos, OffsetDateTime pagoEm, String motivo, long membroId) {
		jdbc.sql(
				"UPDATE equipe.pagamento SET forma = 'manual', estado = 'pago', valor_centavos = ?, pago_em = ?, baixa_manual_motivo = ?, baixa_manual_por = ?, "
						+ "atualizado_em = ? WHERE id = ?")
				.params(valorCentavos, pagoEm, motivo, membroId, agora(), pagamentoId).update();
	}

	public long inserirBaixaManual(long assinaturaId, long clienteId, long valorCentavos, LocalDate vencimento, OffsetDateTime pagoEm, String motivo,
			long membroId) {
		return jdbc.sql(
				"INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, pago_em, baixa_manual_motivo, baixa_manual_por, "
						+ "criado_em, atualizado_em) VALUES (?, ?, ?, 'manual', 'pago', ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(assinaturaId, clienteId, valorCentavos, vencimento, pagoEm, motivo, membroId, agora(), agora()).query(Long.class).single();
	}

	/** As assinaturas que a régua percorre: não canceladas, de cliente {@code ativo} ou {@code suspenso}, pelo id. */
	public List<Long> assinaturasDaRegua() {
		return jdbc.sql("SELECT a.id FROM equipe.assinatura a JOIN equipe.clientes() c ON c.id = a.cliente_id WHERE a.estado <> 'cancelada' "
				+ "AND c.situacao IN ('ativo', 'suspenso') ORDER BY a.id").query(Long.class).list();
	}

	/** As assinaturas do anual parcelado já ligadas e não canceladas (a régua avisa a renovação). */
	public List<Long> parceladasLigadas() {
		return jdbc.sql(
				"SELECT id FROM equipe.assinatura WHERE periodicidade = 'anual_parcelado' AND asaas_parcelamento_id IS NOT NULL AND estado <> 'cancelada' ORDER BY id")
				.query(Long.class).list();
	}

	/** Assinaturas já canceladas cujo cancelamento no Asaas ainda não foi feito (A2). */
	public List<Long> cancelamentosNoAsaasPendentes() {
		return jdbc.sql(
				"SELECT id FROM equipe.assinatura WHERE (cancelamento_no_asaas_pendente AND asaas_assinatura_id IS NOT NULL) OR asaas_duplicada_id IS NOT NULL ORDER BY id")
				.query(Long.class).list();
	}

	/**
	 * Assinaturas ligadas no Asaas, não canceladas (para conferir o valor e a conciliação). Fica de fora a que já foi cancelada no Asaas para valer no fim do período (DAS.8: com
	 * {@code cancelar_em} e sem cancelamento pendente): a assinatura lá não existe mais.
	 */
	public List<Long> ligadasNoAsaas() {
		return jdbc.sql("SELECT id FROM equipe.assinatura WHERE asaas_assinatura_id IS NOT NULL AND estado <> 'cancelada' "
				+ "AND NOT (cancelar_em IS NOT NULL AND NOT cancelamento_no_asaas_pendente) ORDER BY id").query(Long.class)
				.list();
	}

	public Optional<Long> clienteDaAssinatura(long assinaturaId) {
		return jdbc.sql("SELECT cliente_id FROM equipe.assinatura WHERE id = ?").param(assinaturaId).query(Long.class).optional();
	}

	/** O login do responsável da conta de cobrança: o {@code email_cobranca} (nulo sem conta). */
	public @Nullable String emailDeCobranca(long clienteId) {
		return jdbc.sql("SELECT email_cobranca FROM equipe.conta WHERE cliente_id = ?").param(clienteId).query(String.class).optional().orElse(null);
	}

	/** Os eventos da assinatura, do mais novo ao mais velho (com o motivo e o membro: é só da equipe). */
	public List<Map<String, Object>> eventos(long assinaturaId) {
		return jdbc.sql("SELECT e.id, e.acao, e.de, e.para, e.origem, e.motivo, e.em, m.nome AS membro FROM equipe.evento_da_assinatura e "
				+ "LEFT JOIN equipe.membro m ON m.id = e.membro_id WHERE e.assinatura_id = ? ORDER BY e.id DESC LIMIT 200").param(assinaturaId)
				.query((rs, i) -> {
					var m = new LinkedHashMap<String, Object>();
					m.put("id", rs.getLong("id"));
					m.put("acao", rs.getString("acao"));
					m.put("de", rs.getString("de"));
					m.put("para", rs.getString("para"));
					m.put("origem", rs.getString("origem"));
					m.put("motivo", rs.getString("motivo"));
					m.put("em", rs.getObject("em", OffsetDateTime.class).toString());
					m.put("membro", rs.getString("membro"));
					return (Map<String, Object>) m;
				}).list();
	}

	/** As condições da assinatura com o motivo, o autor e o encerramento (só a equipe lê). */
	public List<Map<String, Object>> condicoesDaEquipe(long assinaturaId) {
		return jdbc.sql("SELECT c.id, c.tipo, c.valor, c.inicio, c.fim, c.motivo, c.criado_em, m.nome AS criado_por, c.encerrada_em, c.motivo_do_encerramento "
				+ "FROM equipe.condicao_comercial c LEFT JOIN equipe.membro m ON m.id = c.criado_por WHERE c.assinatura_id = ? ORDER BY c.id DESC")
				.param(assinaturaId).query((rs, i) -> {
					var m = new LinkedHashMap<String, Object>();
					m.put("id", rs.getLong("id"));
					m.put("tipo", rs.getString("tipo"));
					m.put("valor", rs.getObject("valor", Long.class));
					m.put("inicio", rs.getObject("inicio", LocalDate.class).toString());
					LocalDate fim = rs.getObject("fim", LocalDate.class);
					m.put("fim", fim == null ? null : fim.toString());
					m.put("motivo", rs.getString("motivo"));
					m.put("criado_por", rs.getString("criado_por"));
					OffsetDateTime encerrada = rs.getObject("encerrada_em", OffsetDateTime.class);
					m.put("encerrada_em", encerrada == null ? null : encerrada.toString());
					m.put("motivo_do_encerramento", rs.getString("motivo_do_encerramento"));
					return (Map<String, Object>) m;
				}).list();
	}

	/** As cobranças com o motivo da baixa manual (só a equipe lê). */
	public List<Map<String, Object>> pagamentosDaEquipe(long assinaturaId) {
		return jdbc.sql("SELECT id, vencimento, valor_centavos, forma, estado, pago_em, link_fatura, baixa_manual_motivo, asaas_estado FROM equipe.pagamento "
				+ "WHERE assinatura_id = ? ORDER BY vencimento DESC, id DESC").param(assinaturaId).query((rs, i) -> {
					var m = new LinkedHashMap<String, Object>();
					m.put("id", rs.getLong("id"));
					m.put("vencimento", rs.getObject("vencimento", LocalDate.class).toString());
					m.put("valor_centavos", rs.getLong("valor_centavos"));
					m.put("forma", rs.getString("forma"));
					m.put("estado", rs.getString("estado"));
					OffsetDateTime pago = rs.getObject("pago_em", OffsetDateTime.class);
					m.put("pago_em", pago == null ? null : pago.toString());
					m.put("link_fatura", rs.getString("link_fatura"));
					m.put("baixa_manual_motivo", rs.getString("baixa_manual_motivo"));
					m.put("asaas_estado", rs.getString("asaas_estado"));
					return (Map<String, Object>) m;
				}).list();
	}
}
