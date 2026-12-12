package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * Os planos e o preço versionado deles (spec A, D15): nenhum preço no código, tudo no banco, ajustável pela equipe sem deploy. A versão vigente de um plano numa periodicidade é a de maior
 * {@code vigente_desde} até agora; a mudança de preço escolhe, caso a caso, o que acontece com as assinaturas existentes ({@code novas}, {@code todas_em_dias}, {@code todas_agora}), e a
 * escolha fica gravada na versão (quem, quando, por quê e como foi aplicada). O reajuste mora na assinatura como fato com data ({@code reajuste_preco_id}, {@code reajuste_em}).
 */
@Component
@NoPerfilAtendimento
public class PrecosDosPlanos {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	public static final List<String> APLICACOES = List.of("novas", "todas_em_dias", "todas_agora");

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final RepositorioDaCobranca repositorio;
	private final AvisosDaCobranca avisos;
	private final ObjectProvider<DoAsaas> doAsaas;

	PrecosDosPlanos(JdbcClient jdbc, TransactionTemplate transacao, Clock relogio, RepositorioDaCobranca repositorio, AvisosDaCobranca avisos,
			ObjectProvider<DoAsaas> doAsaas) {
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.relogio = relogio;
		this.repositorio = repositorio;
		this.avisos = avisos;
		this.doAsaas = doAsaas;
	}

	/** Um plano da lista e o preço do número de WhatsApp adicional dele (spec O, O7). */
	private record PlanoComPrecoDoNumero(RepositorioDaCobranca.Plano plano, @Nullable Long precoDoNumeroAdicional, @Nullable Integer anualParcelas,
			@Nullable Long anualParcelaCentavos) {
	}

	/** Os planos com todas as versões (a tela "Planos e preços") e a vigente de cada periodicidade. */
	public List<Map<String, Object>> listar() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var planos = new ArrayList<Map<String, Object>>();
			OffsetDateTime agora = OffsetDateTime.now(relogio);
			for (var p : jdbc.sql(
					"SELECT id, codigo, nome, ativo, preco_numero_adicional_centavos, anual_parcelas, anual_parcela_centavos FROM equipe.plano ORDER BY id")
					.query((rs, i) -> new PlanoComPrecoDoNumero(new RepositorioDaCobranca.Plano(rs.getLong("id"), rs.getString("codigo"), rs.getString("nome"),
							rs.getBoolean("ativo")), rs.getObject("preco_numero_adicional_centavos", Long.class), rs.getObject("anual_parcelas", Integer.class),
							rs.getObject("anual_parcela_centavos", Long.class)))
					.list()) {
				var plano = new LinkedHashMap<String, Object>();
				plano.put("codigo", p.plano().codigo());
				plano.put("nome", p.plano().nome());
				plano.put("ativo", p.plano().ativo());
				plano.put("preco_numero_adicional_centavos", p.precoDoNumeroAdicional());
				// O anual parcelado no cartão (spec X lote 4, X16): só cadastro; o total é parcelas x parcela. Nulo = a equipe não definiu.
				if (p.anualParcelas() == null || p.anualParcelaCentavos() == null) {
					plano.put("anual_no_cartao", null);
				}
				else {
					var cartao = new LinkedHashMap<String, Object>();
					cartao.put("parcelas", p.anualParcelas());
					cartao.put("parcela_centavos", p.anualParcelaCentavos());
					cartao.put("total_centavos", Math.multiplyExact((long) p.anualParcelas(), p.anualParcelaCentavos()));
					plano.put("anual_no_cartao", cartao);
				}
				List<Map<String, Object>> precos = jdbc
						.sql("SELECT x.id, x.periodicidade, x.valor_centavos, x.vigente_desde, x.aplicacao, x.dias_para_existentes, "
								+ "x.existentes_a_partir_de, x.motivo, m.nome AS criado_por FROM equipe.preco_do_plano x LEFT JOIN equipe.membro m ON m.id = x.criado_por "
								+ "WHERE x.plano_id = ? ORDER BY x.vigente_desde DESC, x.id DESC")
						.param(p.plano().id()).query((rs, i) -> {
							var m = new LinkedHashMap<String, Object>();
							m.put("id", rs.getLong("id"));
							m.put("periodicidade", rs.getString("periodicidade"));
							m.put("valor_centavos", rs.getLong("valor_centavos"));
							m.put("vigente_desde", rs.getObject("vigente_desde", OffsetDateTime.class).toString());
							m.put("aplicacao", rs.getString("aplicacao"));
							m.put("dias_para_existentes", rs.getObject("dias_para_existentes", Integer.class));
							LocalDate a = rs.getObject("existentes_a_partir_de", LocalDate.class);
							m.put("existentes_a_partir_de", a == null ? null : a.toString());
							m.put("motivo", rs.getString("motivo"));
							m.put("criado_por", rs.getString("criado_por"));
							return (Map<String, Object>) m;
						}).list();
				plano.put("precos", precos);
				var vigentes = new LinkedHashMap<String, Object>();
				for (String periodicidade : List.of("mensal", "anual")) {
					vigentes.put(periodicidade,
							repositorio.precoVigente(p.plano().id(), periodicidade, agora).map(v -> (Object) v.valorCentavos()).orElse(null));
				}
				plano.put("vigentes", vigentes);
				planos.add(plano);
			}
			return planos;
		});
	}

	/** O plano novo nasce inativo, com os dois preços na mesma transação (D15). {@code 409} se o código já existe. */
	public void criarPlano(String codigo, String nome, long mensalCentavos, long anualCentavos, String motivo, Cobranca.Quem quem) {
		try {
			ContextoDoCliente.naCamadaDaEquipe(() -> transacao.execute(status -> {
				OffsetDateTime agora = OffsetDateTime.now(relogio);
				long id = jdbc.sql("INSERT INTO equipe.plano (codigo, nome, ativo) VALUES (?, ?, false) RETURNING id").params(codigo, nome).query(Long.class)
						.single();
				inserirVersao(id, "mensal", mensalCentavos, agora, "novas", null, null, motivo, quem.membroId());
				inserirVersao(id, "anual", anualCentavos, agora, "novas", null, null, motivo, quem.membroId());
				return Boolean.TRUE;
			}));
		}
		catch (DuplicateKeyException repetido) {
			throw new ErroHttp(409, "plano_existente");
		}
		LOG.info("Plano {} criado (inativo) pelo membro {}", codigo, quem.membroId());
	}

	/**
	 * Liga ou desliga o plano, muda o nome e o preço do número de WhatsApp adicional (spec O, O7: só cadastro, nada é cobrado por ele; {@code precoEnviado} com preço nulo
	 * apaga o preço). Desligar não toca nas assinaturas existentes. {@code 404} se não existe.
	 */
	public @Nullable Map<String, Object> alterarPlano(String codigo, @Nullable String nome, @Nullable Boolean ativo, boolean precoEnviado,
			@Nullable Long precoDoNumeroAdicional, boolean anualEnviado, @Nullable Integer anualParcelas, @Nullable Long anualParcelaCentavos,
			Cobranca.Quem quem) {
		record Anual(@Nullable Integer parcelas, @Nullable Long parcelaCentavos) {
			@Nullable
			Map<String, Object> comoMapa() {
				if (parcelas == null || parcelaCentavos == null) {
					return null;
				}
				var m = new LinkedHashMap<String, Object>();
				m.put("parcelas", parcelas);
				m.put("parcela_centavos", parcelaCentavos);
				return m;
			}
		}
		var antes = ContextoDoCliente.naCamadaDaEquipe(() -> anualEnviado
				? jdbc.sql("SELECT anual_parcelas, anual_parcela_centavos FROM equipe.plano WHERE codigo = ?").param(codigo)
						.query((rs, i) -> new Anual(rs.getObject("anual_parcelas", Integer.class), rs.getObject("anual_parcela_centavos", Long.class)))
						.optional()
						.orElse(null)
				: null);
		int linhas = ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql(
				"UPDATE equipe.plano SET nome = coalesce(?, nome), ativo = coalesce(?, ativo), "
						+ "preco_numero_adicional_centavos = CASE WHEN ?::boolean THEN ?::bigint ELSE preco_numero_adicional_centavos END, "
						+ "anual_parcelas = CASE WHEN ?::boolean THEN ?::smallint ELSE anual_parcelas END, "
						+ "anual_parcela_centavos = CASE WHEN ?::boolean THEN ?::bigint ELSE anual_parcela_centavos END WHERE codigo = ?")
				.params(RepositorioDaCobranca.p(nome, ativo, precoEnviado, precoDoNumeroAdicional, anualEnviado, anualParcelas, anualEnviado,
						anualParcelaCentavos, codigo))
				.update());
		if (linhas == 0) {
			throw new ErroHttp(404, "Plano não encontrado");
		}
		LOG.info("Plano {} alterado pelo membro {} (ativo={})", codigo, quem.membroId(), ativo);
		if (!anualEnviado) {
			return null;
		}
		var mudanca = new LinkedHashMap<String, Object>();
		mudanca.put("antes", antes == null ? null : antes.comoMapa());
		mudanca.put("depois", new Anual(anualParcelas, anualParcelaCentavos).comoMapa());
		return mudanca;
	}

	/** A versão nova de preço (CAA.30, CAA.31) e o que acontece com as assinaturas existentes. */
	public Map<String, Object> novaVersao(String codigo, String periodicidade, long valorCentavos, @Nullable OffsetDateTime vigenteDesde, boolean soAData,
			String aplicacao, @Nullable Integer dias, String motivo, Cobranca.Quem quem) {
		record Afetada(long assinaturaId, long clienteId, LocalDate reajusteEm) {
		}
		var resultado = ContextoDoCliente.naCamadaDaEquipe(() -> transacao.execute(status -> {
			var plano = jdbc.sql("SELECT id FROM equipe.plano WHERE codigo = ? FOR UPDATE").param(codigo).query(Long.class).optional()
					.orElseThrow(() -> new ErroHttp(404, "Plano não encontrado"));
			OffsetDateTime agora = OffsetDateTime.now(relogio);
			LocalDate hoje = LocalDate.now(relogio);
			OffsetDateTime desde = vigenteDesde == null ? agora : vigenteDesde;
			if (soAData) {
				LocalDate dia = desde.atZoneSameInstant(relogio.getZone()).toLocalDate();
				if (dia.isBefore(hoje)) {
					throw new ErroHttp(422, "vigente_desde_no_passado");
				}
				desde = dia.equals(hoje) ? agora : desde;
			}
			else if (desde.isBefore(agora.minusSeconds(1))) {
				throw new ErroHttp(422, "vigente_desde_no_passado");
			}
			LocalDate dataDeDesde = desde.atZoneSameInstant(relogio.getZone()).toLocalDate();
			LocalDate aPartirDe = switch (aplicacao) {
				case "todas_em_dias" -> dataDeDesde.plusDays(Objects.requireNonNull(dias));
				case "todas_agora" -> dataDeDesde.isBefore(hoje) ? hoje : dataDeDesde;
				default -> null;
			};
			long precoId;
			try {
				precoId = inserirVersao(plano, periodicidade, valorCentavos, desde, aplicacao, dias, aPartirDe, motivo, quem.membroId());
			}
			catch (DuplicateKeyException mesmaData) {
				throw new ErroHttp(409, "preco_na_mesma_data");
			}
			var afetadas = new ArrayList<Afetada>();
			if (aPartirDe != null) {
				final LocalDate quando = aPartirDe;
				var linhas = jdbc
						.sql("UPDATE equipe.assinatura SET reajuste_preco_id = ?, reajuste_em = ?, atualizado_em = ? WHERE plano_id = ? AND periodicidade = ? "
								+ "AND estado <> 'cancelada' RETURNING id, cliente_id, estado")
						.params(precoId, quando, agora, plano, periodicidade)
						.query((rs, i) -> new Object[]{rs.getLong("id"), rs.getLong("cliente_id"), rs.getString("estado")}).list();
				for (Object[] linha : linhas) {
					long assinatura = (Long) linha[0];
					long cliente = (Long) linha[1];
					repositorio.registrarEvento(assinatura, cliente, "reajuste_marcado", (String) linha[2], (String) linha[2], "equipe",
							"novo preço " + periodicidade + " a partir de " + quando + ": " + motivo, quem.membroId());
					afetadas.add(new Afetada(assinatura, cliente, quando));
				}
			}
			var saida = new LinkedHashMap<String, Object>();
			saida.put("preco",
					Map.of("id", precoId, "periodicidade", periodicidade, "valor_centavos", valorCentavos, "vigente_desde", desde.toString(), "aplicacao",
							aplicacao));
			saida.put("existentes_a_partir_de", aPartirDe == null ? null : aPartirDe.toString());
			saida.put("assinaturas_afetadas", afetadas.size());
			return Map.entry((Map<String, Object>) saida, afetadas);
		}));
		var feito = Objects.requireNonNull(resultado);
		var afetadas = feito.getValue();
		for (Afetada a : afetadas) {
			avisarOResponsavel(a.clienteId(), a.assinaturaId(), a.reajusteEm());
			DoAsaas asaas = doAsaas.getIfAvailable();
			if (asaas != null) {
				asaas.conferirValor(a.assinaturaId());
			}
		}
		LOG.info("Preço novo do plano {} ({}), aplicação {}: {} assinatura(s) afetada(s)", codigo, periodicidade, aplicacao, afetadas.size());
		return feito.getKey();
	}

	private long inserirVersao(long planoId, String periodicidade, long valorCentavos, OffsetDateTime desde, String aplicacao, @Nullable Integer dias,
			@Nullable LocalDate aPartirDe,
			String motivo, long membroId) {
		return jdbc.sql(
				"INSERT INTO equipe.preco_do_plano (plano_id, periodicidade, valor_centavos, vigente_desde, aplicacao, dias_para_existentes, existentes_a_partir_de, "
						+ "motivo, criado_por, criado_em) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")
				.params(RepositorioDaCobranca.p(planoId, periodicidade, valorCentavos, desde, aplicacao, dias, aPartirDe, motivo, membroId,
						OffsetDateTime.now(relogio)))
				.query(Long.class).single();
	}

	/** O aviso ao responsável (D15): o valor novo com as condições dele. Sem e-mail de cobrança ou sem carteiro, a tela da equipe lista quem avisar à mão. */
	private void avisarOResponsavel(long clienteId, long assinaturaId, LocalDate aPartirDe) {
		try {
			ContextoDoCliente.naCamadaDaEquipe(() -> {
				FatosDaCobranca f = repositorio.fatos(clienteId);
				String para = repositorio.emailDeCobranca(clienteId);
				Long valor = f == null ? null : f.valorDoVencimento(aPartirDe);
				if (para == null || valor == null) {
					LOG.warn("Reajuste da assinatura {}: sem e-mail de cobrança, o responsável precisa ser avisado à mão", assinaturaId);
					return null;
				}
				avisos.reajuste(para, assinaturaId, valor, aPartirDe);
				return null;
			});
		}
		catch (RuntimeException semAviso) {
			LOG.warn("O aviso de reajuste da assinatura {} não saiu: {}", assinaturaId, semAviso.getClass().getSimpleName());
		}
	}

	/** As assinaturas não canceladas do plano: a versão, o reajuste pendente e se a versão é a vigente. {@code 404} se o plano não existe. */
	public List<Map<String, Object>> assinaturasDoPlano(String codigo) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			long plano = jdbc.sql("SELECT id FROM equipe.plano WHERE codigo = ?").param(codigo).query(Long.class).optional()
					.orElseThrow(() -> new ErroHttp(404, "Plano não encontrado"));
			OffsetDateTime agora = OffsetDateTime.now(relogio);
			// Primeiro as linhas, depois a versão vigente de cada uma: uma consulta dentro do mapeador de outra pegaria uma segunda conexão do pool
			var linhas = jdbc.sql(
					"SELECT a.id, a.cliente_id, a.periodicidade, a.preco_id, a.reajuste_preco_id, a.reajuste_em, p.valor_centavos FROM equipe.assinatura a "
							+ "LEFT JOIN equipe.preco_do_plano p ON p.id = a.preco_id WHERE a.plano_id = ? AND a.estado <> 'cancelada' ORDER BY a.id")
					.param(plano)
					.query((rs, i) -> {
						var m = new LinkedHashMap<String, Object>();
						m.put("cliente_id", rs.getLong("cliente_id"));
						m.put("assinatura_id", rs.getLong("id"));
						m.put("preco_id", rs.getObject("preco_id", Long.class));
						m.put("valor_centavos", rs.getObject("valor_centavos", Long.class));
						m.put("reajuste_preco_id", rs.getObject("reajuste_preco_id", Long.class));
						LocalDate em = rs.getObject("reajuste_em", LocalDate.class);
						m.put("reajuste_em", em == null ? null : em.toString());
						m.put("periodicidade", rs.getString("periodicidade"));
						return (Map<String, Object>) m;
					}).list();
			for (var m : linhas) {
				var vigente = repositorio.precoVigente(plano, String.valueOf(m.remove("periodicidade")), agora);
				Long precoId = (Long) m.get("preco_id");
				m.put("versao_vigente", precoId != null && vigente.isPresent() && vigente.get().id() == precoId);
			}
			return linhas;
		});
	}
}
