package br.com.confirmia.assistente.base.equipe.ia;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * As camadas da IA que valem hoje (spec I1): as regras fixas (todos os clientes) e o modelo do segmento (todos os clientes do segmento), lidos da última versão publicada.
 * A leitura é por duas funções SECURITY DEFINER do resolvedor ({@code equipe.ia_regras_fixas_publicada}, {@code equipe.ia_segmento_publicado}), porque quem monta o
 * contexto roda na sessão do cliente, que não abre a camada da equipe. Sem cache de propósito: publicar vale na resposta seguinte (CAI1.2); são duas consultas pequenas por pedido.
 */
@Component
@NoPerfilAtendimento
public class CamadasDaIa {

	/** A versão publicada das regras fixas. */
	public record RegrasFixas(int versao, String texto) {
	}

	/** A versão publicada das regras da agenda (AG4, DG4.9). */
	public record RegrasDaAgenda(int versao, String texto) {
	}

	/** A versão publicada do modelo de um segmento; {@code baseSecoes}, {@code retomadas} e {@code ajustes} são JSON em texto. */
	public record ModeloDoSegmento(String segmento, int versao, String nome, String regras, String instrucoes, String baseSecoes, String retomadas,
			String mensagemTransferencia, String ajustes) {
	}

	private final JdbcClient jdbc;

	CamadasDaIa(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** Sem nenhuma versão (a carga da V34 não rodou): 500, porque a IA não pode responder sem as regras. */
	public RegrasFixas regrasFixasPublicadas() {
		return jdbc.sql("SELECT r_versao, r_texto FROM equipe.ia_regras_fixas_publicada()")
				.query((rs, n) -> new RegrasFixas(rs.getInt(1), rs.getString(2))).optional()
				.orElseThrow(() -> new ErroHttp(500, "regras_fixas_sem_versao"));
	}

	/** As regras da agenda que valem hoje: a mesma leitura das regras fixas, pela função {@code equipe.ia_regras_da_agenda_publicada}. */
	public RegrasDaAgenda regrasDaAgendaPublicadas() {
		return jdbc.sql("SELECT r_versao, r_texto FROM equipe.ia_regras_da_agenda_publicada()")
				.query((rs, n) -> new RegrasDaAgenda(rs.getInt(1), rs.getString(2))).optional()
				.orElseThrow(() -> new ErroHttp(500, "regras_da_agenda_sem_versao"));
	}

	public Optional<ModeloDoSegmento> segmentoPublicado(String segmento) {
		return jdbc.sql("SELECT r_versao, r_nome, r_regras, r_instrucoes, r_base_secoes, r_retomadas, r_mensagem_transferencia, r_ajustes "
				+ "FROM equipe.ia_segmento_publicado(?)").param(segmento)
				.query((rs, n) -> new ModeloDoSegmento(segmento, rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
						rs.getString(6), rs.getString(7), rs.getString(8)))
				.optional();
	}

	/** Uma versão específica do modelo de um segmento (a da ficha: "Modelo vN disponível" compara a versão do cliente com a publicada). */
	public Optional<ModeloDoSegmento> segmentoNaVersao(String segmento, int versao) {
		return jdbc.sql("SELECT r_versao, r_nome, r_regras, r_instrucoes, r_base_secoes, r_retomadas, r_mensagem_transferencia, r_ajustes "
				+ "FROM equipe.ia_segmento_versao(?, ?)").params(segmento, versao)
				.query((rs, n) -> new ModeloDoSegmento(segmento, rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
						rs.getString(6), rs.getString(7), rs.getString(8)))
				.optional();
	}

	/** A última versão de um segmento publicado (spec I3: {@code GET /api/atendimento/nichos} lê do banco). */
	public record SegmentoPublicado(String segmento, int versao, String nome) {
	}

	public List<SegmentoPublicado> segmentosPublicados() {
		return jdbc.sql("SELECT r_segmento, r_versao, r_nome FROM equipe.ia_segmentos_publicados() ORDER BY r_segmento")
				.query((rs, n) -> new SegmentoPublicado(rs.getString(1), rs.getInt(2), rs.getString(3))).list();
	}

	/** O segmento do próprio cliente do contexto (o da ativação), ou vazio se ele não tem ativação (a instalação). Nunca o de outro cliente. */
	public Optional<String> segmentoDoClienteAtual() {
		return jdbc.sql("SELECT equipe.ia_segmento_do_cliente_atual()").query(String.class).optional().filter(s -> !s.isBlank());
	}
}
