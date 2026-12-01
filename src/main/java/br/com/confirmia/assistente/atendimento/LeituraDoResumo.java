package br.com.confirmia.assistente.atendimento;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.indicadores.SaudeESombra;
import br.com.confirmia.assistente.atendimento.indicadores.SemRespostaAgora;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.ResumoDoCliente;
import br.com.confirmia.assistente.base.limites.ConsumoDoCliente;
import br.com.confirmia.assistente.base.limites.LimitesDoCliente;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lê, <b>dentro do contexto do cliente</b>, os números da fotografia dele (spec Suporte, S1, D3): só contagens, estados e datas, cada um vindo do código que já existe
 * ({@link SaudeESombra}, {@link SemRespostaAgora}, {@link ConsumoDoCliente}, {@link LimitesDoCliente}); nenhuma agregação nova sobre mensagens além da data da última recebida.
 * Nunca lê o conteúdo, o {@code jid}, o telefone nem o nome de contato. Mora no atendimento (e não no módulo do suporte) porque usa os subpacotes dele.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class LeituraDoResumo {

	/** A janela das falhas do resumo (D3). */
	static final Duration JANELA_DAS_FALHAS = Duration.ofHours(24);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final SaudeESombra saude;
	private final SemRespostaAgora semResposta;
	private final ConsumoDoCliente consumo;
	private final LimitesDoCliente limites;

	LeituraDoResumo(JdbcClient jdbc, Clock relogio, SaudeESombra saude, SemRespostaAgora semResposta, ConsumoDoCliente consumo, LimitesDoCliente limites) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.saude = saude;
		this.semResposta = semResposta;
		this.consumo = consumo;
		this.limites = limites;
	}

	private record Contagem(int total, int conectados) {
	}

	private record PiorStatus(String status, @Nullable String desde) {
	}

	public ResumoDoCliente.Medidas medir() {
		Contagem numeros = jdbc.sql("SELECT count(*) AS total, count(*) FILTER (WHERE status = 'conectado') AS conectados FROM numero WHERE ativo")
				.query((rs, i) -> new Contagem(rs.getInt("total"), rs.getInt("conectados"))).single();
		PiorStatus pior = jdbc.sql("SELECT status, status_em FROM numero WHERE ativo ORDER BY CASE status WHEN 'desconectado' THEN 0 WHEN 'conectando' THEN 1 "
				+ "WHEN 'desconhecido' THEN 2 ELSE 3 END, status_em NULLS LAST, id LIMIT 1")
				.query((rs, i) -> new PiorStatus(rs.getString("status"), rs.getString("status_em")))
				.optional().orElse(null);
		String ultimaRecebida = jdbc.sql("SELECT max(criado_em) FROM mensagem WHERE papel = 'user'").query(String.class).optional().orElse(null);
		LocalDateTime agora = LocalDateTime.now(relogio);
		int falhas = saude.falhas(agora.minus(JANELA_DAS_FALHAS), agora);
		// "esperando a equipe" (definição única) e "sem resposta agora" (outro indicador): a fotografia guarda os dois (spec U5, U9)
		int esperando = (int) EsperandoAEquipe.contar(jdbc, null);
		int semRespostaAgora = ((Number) Objects.requireNonNull(semResposta.listar(null, 0).get("total"))).intValue();
		BigDecimal custo = consumo.custoDoMes();
		BigDecimal limite = limites.doCliente().custoIaMesUsd();
		return new ResumoDoCliente.Medidas(numeros.total(), numeros.conectados(), pior == null ? null : pior.status(), pior == null ? null : pior.desde(),
				ultimaRecebida,
				falhas, esperando, semRespostaAgora, custo, limite, percentual(custo, limite), avisosDoMes(agora));
	}

	/** Os avisos de limite do mês (F3b) por tipo: só o total e a data do último, em JSON ({@code {tipo: {total, ultimo_em}}}). */
	private String avisosDoMes(LocalDateTime agora) {
		LocalDateTime primeiro = agora.toLocalDate().withDayOfMonth(1).atStartOfDay();
		var porTipo = new java.util.LinkedHashMap<String, Map<String, Object>>();
		jdbc.sql(
				"SELECT tipo, count(*) AS total, max(criado_em) AS ultimo FROM aviso_de_limite WHERE criado_em >= ? AND criado_em < ? GROUP BY tipo ORDER BY tipo")
				.params(primeiro.toString(), primeiro.plusMonths(1).toString()).query((rs, i) -> {
					var aviso = new java.util.LinkedHashMap<String, Object>();
					aviso.put("total", rs.getInt("total"));
					aviso.put("ultimo_em", rs.getString("ultimo"));
					porTipo.put(rs.getString("tipo"), aviso);
					return aviso;
				}).list();
		return JSON.writeValueAsString(porTipo);
	}

	/** O custo do mês sobre o limite, em % inteira (para baixo); sem limite, ou com limite zero, não há percentual. */
	static @Nullable Integer percentual(BigDecimal custo, @Nullable BigDecimal limite) {
		if (limite == null || limite.signum() <= 0) {
			return null;
		}
		return custo.multiply(BigDecimal.valueOf(100)).divide(limite, 0, RoundingMode.FLOOR).intValue();
	}
}
