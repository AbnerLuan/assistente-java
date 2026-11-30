package br.com.confirmia.assistente.base.equipe.suporte;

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

	/** Os últimos acessos da equipe ao cliente, o mais recente primeiro (quem, em que modo, com que motivo e quando). */
	public List<Map<String, Object>> acessos(long clienteId, int limite) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> new ArrayList<>(jdbc
				.sql("SELECT m.nome AS membro, a.modo, a.motivo, a.aberto_em, a.encerrado_em FROM equipe.acesso a "
						+ "JOIN equipe.membro m ON m.id = a.membro_id WHERE a.cliente_id = ? ORDER BY a.aberto_em DESC, a.id DESC LIMIT ?")
				.params(clienteId, limite)
				.query((rs, i) -> {
					var m = new LinkedHashMap<String, Object>();
					m.put("membro", rs.getString("membro"));
					m.put("modo", rs.getString("modo"));
					m.put("motivo", rs.getString("motivo"));
					m.put("aberto_em", rs.getString("aberto_em"));
					m.put("encerrado_em", rs.getString("encerrado_em"));
					return (Map<String, Object>) m;
				}).list()));
	}
}
