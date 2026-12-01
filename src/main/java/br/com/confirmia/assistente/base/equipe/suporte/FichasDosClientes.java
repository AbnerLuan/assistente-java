package br.com.confirmia.assistente.base.equipe.suporte;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cadastral.RepositorioDosDados;

/**
 * O que a ficha do cliente lê da camada da equipe além da fotografia (spec Suporte, S2): a conta, a ativação, a assinatura com o plano e as cobranças, e os acessos da equipe
 * ao cliente. Tudo na camada ({@code ContextoDoCliente.naCamadaDaEquipe}): a ficha nunca entra no contexto do cliente. Só dados da equipe: nenhum identificador do gateway de
 * cobrança, nenhum link de fatura.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class FichasDosClientes {

	private static final int COBRANCAS_NA_FICHA = 10;
	/** Aberturas seguidas a até este tempo uma da outra (mesma pessoa, modo e motivo) viram uma linha só na lista de acessos. */
	static final int INTERVALO_DO_GRUPO_MINUTOS = 15;
	/** Quantas aberturas recentes o agrupamento lê (a lista mostra só as últimas linhas). */
	private static final int JANELA_DE_LEITURA = 1000;

	private final JdbcClient jdbc;
	private final RepositorioDosDados dados;

	FichasDosClientes(JdbcClient jdbc, RepositorioDosDados dados) {
		this.dados = dados;
		this.jdbc = jdbc;
	}

	/** Spec U5, U13: o telefone do responsável nos dados cadastrais vigentes (a fonte única para exibir); {@code null} se eles não têm. */
	public @Nullable String telefoneDoResponsavelNosDados(long clienteId) {
		var vigente = ContextoDoCliente.naCamadaDaEquipe(() -> dados.vigente(clienteId));
		String telefone = vigente == null ? null : vigente.dados().get("responsavel_telefone");
		return telefone == null || telefone.isBlank() ? null : telefone;
	}

	/**
	 * A conta do cliente: o cadastro de cobrança ({@code equipe.conta}) e a ativação ({@code equipe.ativacao}: nicho, origem e aprovação). {@code null} se não há nenhum
	 * dos dois (o cliente da instalação, por exemplo). O {@code criado_em} é o da ativação, ou o da conta se não houver ativação.
	 */
	public @Nullable Map<String, Object> conta(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var cadastro = jdbc.sql("SELECT razao_social, documento, email_cobranca, criado_em FROM equipe.conta WHERE cliente_id = ?").param(clienteId)
					.query((rs, i) -> {
						var m = new LinkedHashMap<String, Object>();
						m.put("razao_social", rs.getString("razao_social"));
						m.put("documento", rs.getString("documento"));
						m.put("email_cobranca", rs.getString("email_cobranca"));
						m.put("criado_em", rs.getString("criado_em"));
						return m;
					}).optional().orElse(null);
			var ativacao = jdbc.sql("SELECT nicho, origem, criado_em, aprovado_em FROM equipe.ativacao WHERE cliente_id = ?").param(clienteId)
					.query((rs, i) -> {
						var m = new LinkedHashMap<String, Object>();
						m.put("nicho", rs.getString("nicho"));
						m.put("origem", rs.getString("origem"));
						m.put("criado_em", rs.getString("criado_em"));
						m.put("aprovado_em", rs.getString("aprovado_em"));
						return m;
					}).optional().orElse(null);
			if (cadastro == null && ativacao == null) {
				return null;
			}
			var conta = new LinkedHashMap<String, Object>();
			conta.put("razao_social", cadastro == null ? null : cadastro.get("razao_social"));
			conta.put("documento", cadastro == null ? null : cadastro.get("documento"));
			conta.put("email_cobranca", cadastro == null ? null : cadastro.get("email_cobranca"));
			conta.put("nicho", ativacao == null ? null : ativacao.get("nicho"));
			conta.put("origem", ativacao == null ? null : ativacao.get("origem"));
			conta.put("aprovado_em", ativacao == null ? null : ativacao.get("aprovado_em"));
			conta.put("criado_em", ativacao != null ? ativacao.get("criado_em") : Objects.requireNonNull(cadastro).get("criado_em"));
			return conta;
		});
	}

	/** A assinatura do cliente (a viva, ou a última cancelada) com o plano e as últimas cobranças; {@code null} sem assinatura. */
	public @Nullable Map<String, Object> assinatura(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			Map<String, Object> assinatura = jdbc
					.sql("SELECT a.id, a.estado, a.periodicidade, a.cortesia, a.teste_ate, a.criado_em, p.codigo, p.nome, "
							// O preço vem da versão vigente do plano (spec A, V29); a coluna da F4 só vale para o plano que ainda não tem versão
							+ "coalesce((SELECT x.valor_centavos FROM equipe.preco_do_plano x WHERE x.plano_id = p.id AND x.periodicidade = 'mensal' AND x.vigente_desde <= now() "
							+ "ORDER BY x.vigente_desde DESC LIMIT 1), p.preco_mensal_centavos, 0) AS preco_mensal_centavos "
							+ "FROM equipe.assinatura a JOIN equipe.plano p ON p.id = a.plano_id WHERE a.cliente_id = ? ORDER BY (a.estado <> 'cancelada') DESC, a.id DESC LIMIT 1")
					.param(clienteId).query((rs, i) -> {
						var m = new LinkedHashMap<String, Object>();
						m.put("id", rs.getLong("id"));
						m.put("estado", rs.getString("estado"));
						m.put("plano", rs.getString("codigo"));
						m.put("plano_nome", rs.getString("nome"));
						m.put("preco_mensal_centavos", rs.getLong("preco_mensal_centavos"));
						m.put("periodicidade", rs.getString("periodicidade"));
						m.put("cortesia", rs.getBoolean("cortesia"));
						m.put("teste_ate", rs.getString("teste_ate"));
						m.put("criado_em", rs.getString("criado_em"));
						return (Map<String, Object>) m;
					}).optional().orElse(null);
			if (assinatura == null) {
				return null;
			}
			List<Map<String, Object>> cobrancas = jdbc
					.sql("SELECT vencimento, valor_centavos, forma, estado, pago_em FROM equipe.pagamento WHERE cliente_id = ? "
							+ "ORDER BY vencimento DESC, id DESC LIMIT ?")
					.params(clienteId, COBRANCAS_NA_FICHA).query((rs, i) -> {
						var m = new LinkedHashMap<String, Object>();
						m.put("vencimento", rs.getString("vencimento"));
						m.put("valor_centavos", rs.getLong("valor_centavos"));
						m.put("forma", rs.getString("forma"));
						m.put("estado", rs.getString("estado"));
						m.put("pago_em", rs.getString("pago_em"));
						return (Map<String, Object>) m;
					}).list();
			assinatura.put("cobrancas", cobrancas);
			assinatura.remove("id");
			return assinatura;
		});
	}

	/**
	 * Os últimos acessos da equipe ao cliente, o mais recente primeiro, com as aberturas seguidas juntas (spec U5 lote 3, U7): a mesma pessoa, no mesmo modo e com o mesmo
	 * motivo, cada abertura a até {@link #INTERVALO_DO_GRUPO_MINUTOS} minutos da anterior, vira uma linha ("ilha" de aberturas). Cada linha traz quem, o modo, o motivo, o começo
	 * ({@code aberto_em}, a primeira abertura), o {@code fim} (o último encerramento ou vencimento; nulo enquanto algum acesso do grupo ainda vale), quantas {@code aberturas}
	 * e a {@code situacao}: {@code aberto} (algum ainda vale agora), {@code vencido} (nenhum vale e algum passou da validade sem ser encerrado) ou {@code encerrado}.
	 * A auditoria do cliente não muda: segue uma linha por abertura e por encerramento.
	 */
	public List<Map<String, Object>> acessos(long clienteId, int limite, Instant agora) {
		OffsetDateTime referencia = agora.atOffset(ZoneOffset.UTC);
		return ContextoDoCliente.naCamadaDaEquipe(() -> new ArrayList<>(jdbc.sql("""
				WITH recentes AS (
				  SELECT a.id, a.membro_id, m.nome AS membro, a.modo, a.motivo, a.aberto_em, a.expira_em, a.encerrado_em
				    FROM equipe.acesso a JOIN equipe.membro m ON m.id = a.membro_id
				   WHERE a.cliente_id = :cliente ORDER BY a.aberto_em DESC, a.id DESC LIMIT :janela
				), marcados AS (
				  SELECT r.*, CASE WHEN lag(r.aberto_em) OVER w IS NULL
				                     OR r.aberto_em - lag(r.aberto_em) OVER w > make_interval(mins => :intervalo) THEN 1 ELSE 0 END AS comeco
				    FROM recentes r
				  WINDOW w AS (PARTITION BY r.membro_id, r.modo, r.motivo ORDER BY r.aberto_em, r.id)
				), ilhas AS (
				  SELECT marcados.*, sum(comeco) OVER (PARTITION BY membro_id, modo, motivo ORDER BY aberto_em, id) AS ilha FROM marcados
				)
				SELECT membro, modo, motivo, min(aberto_em) AS aberto_em, count(*) AS aberturas,
				       bool_or(encerrado_em IS NULL AND expira_em > :agora) AS aberto,
				       bool_or(encerrado_em IS NULL AND expira_em <= :agora) AS vencido,
				       max(coalesce(encerrado_em, expira_em)) AS fim
				  FROM ilhas GROUP BY membro_id, membro, modo, motivo, ilha
				 ORDER BY min(aberto_em) DESC, max(id) DESC LIMIT :limite
				""").param("cliente", clienteId).param("janela", JANELA_DE_LEITURA).param("intervalo", INTERVALO_DO_GRUPO_MINUTOS)
				.param("agora", referencia).param("limite", limite).query((rs, i) -> {
					boolean aberto = rs.getBoolean("aberto");
					boolean vencido = rs.getBoolean("vencido");
					String situacao = aberto ? "aberto" : vencido ? "vencido" : "encerrado";
					var m = new LinkedHashMap<String, Object>();
					m.put("membro", rs.getString("membro"));
					m.put("modo", rs.getString("modo"));
					m.put("motivo", rs.getString("motivo"));
					m.put("aberto_em", rs.getString("aberto_em"));
					m.put("fim", aberto ? null : rs.getString("fim"));
					m.put("aberturas", rs.getInt("aberturas"));
					m.put("situacao", situacao);
					m.put("encerrado_em", "encerrado".equals(situacao) ? rs.getString("fim") : null);
					return (Map<String, Object>) m;
				}).list()));
	}
}
