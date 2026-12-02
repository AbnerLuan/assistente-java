package br.com.confirmia.assistente.base.equipe.ia;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Ler o que a tela de Configurações da IA mostra e guardar o rascunho (spec I2): o histórico das versões das regras fixas e dos modelos de segmento, o rascunho de cada camada
 * e quantos clientes usam um segmento. Tudo na camada da equipe (a sessão do cliente não a abre); publicar é do {@link PublicacaoDasCamadas}. As datas saem em ISO com Z e
 * {@code publicado_por} vira o nome do membro (vazio se o membro não existe mais ou se a versão veio da carga da migração).
 */
@Component
@NoPerfilAtendimento
public class EdicaoDasCamadas {

	public static final String CAMADA_REGRAS_FIXAS = "regras_fixas";
	public static final String CAMADA_REGRAS_DA_AGENDA = "regras_da_agenda";

	/** Uma versão das regras fixas; {@code texto} vem vazio na lista do histórico. */
	public record VersaoDasRegras(int versao, String texto, int tamanho, String publicadoEm, @Nullable String publicadoPor, String motivo) {
	}

	/** Uma versão do modelo de um segmento; {@code baseSecoes}, {@code retomadas} e {@code ajustes} são JSON em texto. */
	public record VersaoDoModelo(String segmento, int versao, String nome, String regras, String instrucoes, String baseSecoes, String retomadas,
			String mensagemTransferencia, String ajustes, String publicadoEm, @Nullable String publicadoPor, String motivo) {
	}

	/** O rascunho de uma camada: {@code conteudo} é o JSON em texto. */
	public record Rascunho(String camada, String conteudo, @Nullable Integer baseVersao, String atualizadoEm, @Nullable String atualizadoPor) {
	}

	/** Um segmento na lista: a versão publicada mais recente (vazia se só há rascunho) e o rascunho. */
	public record SegmentoNaLista(String segmento, @Nullable String nome, @Nullable Integer versao, boolean comRascunho) {
	}

	/** Quantos clientes e quantos números usam um segmento (o {@code nicho} do número). */
	public record Uso(int clientes, int numeros) {
		public static final Uso NENHUM = new Uso(0, 0);
	}

	private static final RowMapper<VersaoDasRegras> REGRAS = (rs, i) -> new VersaoDasRegras(rs.getInt("versao"), rs.getString("texto"), rs.getInt("tamanho"),
			rs.getString("em"), rs.getString("quem"), rs.getString("motivo"));

	private static final RowMapper<VersaoDoModelo> MODELO = (rs, i) -> new VersaoDoModelo(rs.getString("segmento"), rs.getInt("versao"), rs.getString("nome"),
			rs.getString("regras"), rs.getString("instrucoes"), rs.getString("base_secoes"), rs.getString("retomadas"), rs.getString("mensagem_transferencia"),
			rs.getString("ajustes"), rs.getString("em"), rs.getString("quem"), rs.getString("motivo"));

	private static final RowMapper<Rascunho> RASCUNHO = (rs, i) -> {
		int base = rs.getInt("base_versao");
		return new Rascunho(rs.getString("camada"), rs.getString("conteudo"), rs.wasNull() ? null : base, rs.getString("em"), rs.getString("quem"));
	};

	private final JdbcClient jdbc;

	EdicaoDasCamadas(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	private static String iso(String coluna) {
		return "to_char(" + coluna + " AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"')";
	}

	private static String quem(String coluna) {
		return "(SELECT m.nome FROM equipe.membro m WHERE m.id = " + coluna + ")";
	}

	// --- regras fixas ---

	/** O histórico das regras fixas, da mais nova para a mais antiga, sem o texto. */
	public List<VersaoDasRegras> historicoDasRegras() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT versao, '' AS texto, length(texto) AS tamanho, " + iso("publicado_em") + " AS em, "
				+ quem("publicado_por") + " AS quem, motivo FROM equipe.ia_regras_fixas_versao ORDER BY versao DESC").query(REGRAS).list());
	}

	public Optional<VersaoDasRegras> versaoDasRegras(int versao) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT versao, texto, length(texto) AS tamanho, " + iso("publicado_em") + " AS em, "
				+ quem("publicado_por") + " AS quem, motivo FROM equipe.ia_regras_fixas_versao WHERE versao = ?").param(versao).query(REGRAS).optional());
	}

	public Optional<VersaoDasRegras> ultimaDasRegras() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT versao, texto, length(texto) AS tamanho, " + iso("publicado_em") + " AS em, "
				+ quem("publicado_por") + " AS quem, motivo FROM equipe.ia_regras_fixas_versao ORDER BY versao DESC LIMIT 1").query(REGRAS).optional());
	}

	// --- regras da agenda (AG4, DG4.9): o mesmo desenho das regras fixas, outra tabela ---

	private static final String DA_AGENDA = " FROM equipe.ia_regras_da_agenda_versao";

	public List<VersaoDasRegras> historicoDasRegrasDaAgenda() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT versao, '' AS texto, length(texto) AS tamanho, " + iso("publicado_em") + " AS em, "
				+ quem("publicado_por") + " AS quem, motivo" + DA_AGENDA + " ORDER BY versao DESC").query(REGRAS).list());
	}

	public Optional<VersaoDasRegras> versaoDasRegrasDaAgenda(int versao) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT versao, texto, length(texto) AS tamanho, " + iso("publicado_em") + " AS em, "
				+ quem("publicado_por") + " AS quem, motivo" + DA_AGENDA + " WHERE versao = ?").param(versao).query(REGRAS).optional());
	}

	public Optional<VersaoDasRegras> ultimaDasRegrasDaAgenda() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT versao, texto, length(texto) AS tamanho, " + iso("publicado_em") + " AS em, "
				+ quem("publicado_por") + " AS quem, motivo" + DA_AGENDA + " ORDER BY versao DESC LIMIT 1").query(REGRAS).optional());
	}

	// --- modelos de segmento ---

	private static final String COLUNAS_DO_MODELO = "segmento, versao, nome, regras, instrucoes, base_secoes::text AS base_secoes, retomadas::text AS retomadas, "
			+ "mensagem_transferencia, ajustes::text AS ajustes, " + iso("publicado_em") + " AS em, " + quem("publicado_por") + " AS quem, motivo";

	public List<VersaoDoModelo> historicoDoSegmento(String segmento) {
		return ContextoDoCliente.naCamadaDaEquipe(
				() -> jdbc.sql("SELECT " + COLUNAS_DO_MODELO + " FROM equipe.ia_modelo_segmento_versao WHERE segmento = ? ORDER BY versao DESC")
						.param(segmento).query(MODELO).list());
	}

	public Optional<VersaoDoModelo> versaoDoSegmento(String segmento, int versao) {
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> jdbc.sql("SELECT " + COLUNAS_DO_MODELO + " FROM equipe.ia_modelo_segmento_versao WHERE segmento = ? AND versao = ?")
						.params(segmento, versao).query(MODELO).optional());
	}

	public Optional<VersaoDoModelo> ultimaDoSegmento(String segmento) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT " + COLUNAS_DO_MODELO
				+ " FROM equipe.ia_modelo_segmento_versao WHERE segmento = ? ORDER BY versao DESC LIMIT 1").param(segmento).query(MODELO).optional());
	}

	/** Os segmentos que têm versão publicada ou rascunho, por chave; {@code reservado} fica de fora (a linha dos ajustes padrão). */
	public List<SegmentoNaLista> segmentos(String reservado) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc
				.sql("""
						SELECT s.segmento, u.nome, u.versao, EXISTS (SELECT 1 FROM equipe.ia_rascunho r WHERE r.camada = 'segmento:' || s.segmento) AS com_rascunho
						FROM (SELECT segmento FROM equipe.ia_modelo_segmento_versao
						      UNION SELECT substring(camada FROM 10) FROM equipe.ia_rascunho WHERE camada LIKE 'segmento:%') s
						LEFT JOIN LATERAL (SELECT v.nome, v.versao FROM equipe.ia_modelo_segmento_versao v WHERE v.segmento = s.segmento ORDER BY v.versao DESC LIMIT 1) u ON true
						WHERE s.segmento <> ? ORDER BY s.segmento""")
				.param(reservado).query((rs, i) -> {
					int versao = rs.getInt("versao");
					return new SegmentoNaLista(rs.getString("segmento"), rs.getString("nome"), rs.wasNull() ? null : versao, rs.getBoolean("com_rascunho"));
				}).list());
	}

	/**
	 * Quantos clientes e números usam cada segmento: entra em cada cliente pelo caminho explícito da equipe e conta os números pelo {@code nicho} dele (o que a IA lê). A
	 * contagem é de agora; não há cache.
	 */
	public Map<String, Uso> usoPorSegmento() {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			var clientes = jdbc.sql("SELECT id FROM equipe.clientes() ORDER BY id").query(Long.class).list();
			var numeros = new LinkedHashMap<String, Integer>();
			var porCliente = new LinkedHashMap<String, Integer>();
			for (long id : clientes) {
				var doCliente = ContextoDoCliente.entrarNoCliente(new IdDoCliente(id),
						() -> jdbc.sql("SELECT nicho, count(*) AS n FROM atendimento_config WHERE nicho IS NOT NULL GROUP BY nicho")
								.query((rs, i) -> Map.entry(rs.getString(1), rs.getInt(2)))
								.list());
				for (var linha : doCliente) {
					numeros.merge(linha.getKey(), linha.getValue(), Integer::sum);
					porCliente.merge(linha.getKey(), 1, Integer::sum);
				}
			}
			var saida = new LinkedHashMap<String, Uso>();
			numeros.forEach((segmento, n) -> saida.put(segmento, new Uso(porCliente.getOrDefault(segmento, 0), n)));
			return saida;
		});
	}

	// --- rascunhos ---

	public Optional<Rascunho> rascunho(String camada) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("SELECT camada, conteudo::text AS conteudo, base_versao, " + iso("atualizado_em") + " AS em, "
				+ quem("atualizado_por") + " AS quem FROM equipe.ia_rascunho WHERE camada = ?").param(camada).query(RASCUNHO).optional());
	}

	/** Grava (ou troca) o rascunho da camada; {@code agora} é o relógio injetado do chamador. */
	public void gravarRascunho(String camada, String conteudoJson, @Nullable Integer baseVersao, java.time.OffsetDateTime agora, long membroId) {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("INSERT INTO equipe.ia_rascunho (camada, conteudo, base_versao, atualizado_em, atualizado_por) "
				+ "VALUES (?, ?::jsonb, ?, ?, ?) ON CONFLICT (camada) DO UPDATE SET conteudo = EXCLUDED.conteudo, base_versao = EXCLUDED.base_versao, "
				+ "atualizado_em = EXCLUDED.atualizado_em, atualizado_por = EXCLUDED.atualizado_por")
				.params(java.util.Arrays.<@Nullable Object>asList(camada, conteudoJson, baseVersao, agora, membroId))
				.update());
	}

	public void apagarRascunho(String camada) {
		ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("DELETE FROM equipe.ia_rascunho WHERE camada = ?").param(camada).update());
	}
}
