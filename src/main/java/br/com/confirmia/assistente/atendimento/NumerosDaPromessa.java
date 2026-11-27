package br.com.confirmia.assistente.atendimento;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.atendimento.indicadores.CalculoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores;
import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.indicadores.SemRespostaAgora;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os números da promessa do Deu Retorno para o Início do painel do cliente (spec P, D7): a mesma conta dos indicadores da spec 15 ({@link CalculoDosIndicadores}, sob o RLS),
 * sem SQL novo de agregação, e só números: nunca telefone, nome de contato nem {@code jid}. Retomadas e próximos passos (agenda) ficam {@code null} até o bloco "atendimento que
 * vende" e a tela diz "em breve".
 */
@Component
@NoPerfilAtendimento
public class NumerosDaPromessa {

	/**
	 * Os números de um período; {@code foraDoHorario} são as conversas respondidas fora do horário (o "aha" do Início), {@code null} quando nenhum número ativo do cliente tem horário
	 * configurado (sem horário, tudo contaria como fora e o destaque inflaria).
	 */
	public record Periodos(long atendidas, @JsonProperty("fora_do_horario") @Nullable Long foraDoHorario,
			@JsonProperty("primeira_resposta_mediana_s") @Nullable Double primeiraRespostaMedianaS) {
	}

	/** O período da conta (datas ISO, o dia de hoje incluído). */
	public record Janela(String desde, String ate) {
	}

	@JsonPropertyOrder({"periodo", "atendidas", "fora_do_horario", "primeira_resposta_mediana_s", "esperando_agora", "sem_resposta_agora",
			"passadas_para_a_equipe", "anterior",
			"retomadas", "proximos_passos"})
	public record Inicio(Janela periodo, long atendidas, @JsonProperty("fora_do_horario") @Nullable Long foraDoHorario,
			@JsonProperty("primeira_resposta_mediana_s") @Nullable Double primeiraRespostaMedianaS, @JsonProperty("esperando_agora") long esperandoAgora,
			@JsonProperty("sem_resposta_agora") long semRespostaAgora, @JsonProperty("passadas_para_a_equipe") long passadasParaAEquipe, Periodos anterior,
			@Nullable Long retomadas, @JsonProperty("proximos_passos") @Nullable Long proximosPassos) {
	}

	private final CalculoDosIndicadores calculo;
	private final SemRespostaAgora semResposta;
	private final JdbcClient jdbc;

	NumerosDaPromessa(CalculoDosIndicadores calculo, SemRespostaAgora semResposta, JdbcClient jdbc) {
		this.calculo = calculo;
		this.semResposta = semResposta;
		this.jdbc = jdbc;
	}

	/** Os números dos últimos {@code dias} dias (hoje incluído) e do período anterior de mesmo tamanho. */
	public Inicio inicio(int dias) {
		LocalDate hoje = calculo.hoje();
		var periodo = new Periodo(hoje.minusDays(dias - 1L), hoje);
		var comHorario = numerosComHorario();
		var atual = calculo.totais(periodo, comHorario);
		var anterior = calculo.totais(PeriodoDosIndicadores.anterior(periodo), comHorario);
		long esperando = jdbc.sql("SELECT count(*) FROM atendimento_conversa WHERE estado = 'humano' AND aguardando_humano_desde IS NOT NULL")
				.query(Long.class).single();
		long semResposta = inteiro(this.semResposta.listar(null, 1), "total");
		boolean contaOForaDoHorario = !comHorario.isEmpty();
		return new Inicio(new Janela(periodo.desde().toString(), periodo.ate().toString()), atendidas(atual), contaOForaDoHorario ? foraDoHorario(atual) : null,
				mediana(atual), esperando, semResposta, transferencias(atual),
				new Periodos(atendidas(anterior), contaOForaDoHorario ? foraDoHorario(anterior) : null, mediana(anterior)), null, null);
	}

	/**
	 * Os números ativos do cliente com ao menos uma faixa de horário (o {@code horario_json} guarda as faixas como listas de pares). Só eles entram na conta do fora do horário
	 * (um número sem horário contaria tudo como fora); o destaque só some quando nenhum número ativo tem horário.
	 */
	private Set<Long> numerosComHorario() {
		return jdbc.sql("SELECT c.numero_id, c.horario_json FROM atendimento_config c JOIN numero n ON n.id = c.numero_id WHERE n.ativo")
				.query((rs, n) -> new Object[]{rs.getLong(1), rs.getString(2)}).list().stream()
				.filter(l -> l[1] instanceof String json && json.matches("(?s).*\\[\\s*\\[.*"))
				.map(l -> (Long) l[0]).collect(Collectors.toSet());
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> grupo(Map<String, Object> totais, String chave) {
		return (Map<String, Object>) Objects.requireNonNull(totais.get(chave), chave);
	}

	private static long inteiro(Map<String, Object> mapa, String chave) {
		return ((Number) Objects.requireNonNull(mapa.get(chave), chave)).longValue();
	}

	private static long atendidas(Map<String, Object> totais) {
		return inteiro(grupo(totais, "volume"), "conversas_atendidas");
	}

	private static long foraDoHorario(Map<String, Object> totais) {
		return inteiro(grupo(totais, "fora_do_horario"), "respondidas");
	}

	private static long transferencias(Map<String, Object> totais) {
		return inteiro(grupo(totais, "transferencias"), "total");
	}

	@SuppressWarnings("unchecked")
	private static @Nullable Double mediana(Map<String, Object> totais) {
		var primeira = (Map<String, Object>) Objects.requireNonNull(grupo(totais, "tempos").get("primeira_resposta"));
		return primeira.get("mediana_s") instanceof Number n ? n.doubleValue() : null;
	}
}
