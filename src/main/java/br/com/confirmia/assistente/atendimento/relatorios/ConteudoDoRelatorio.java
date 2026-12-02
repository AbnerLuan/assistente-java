package br.com.confirmia.assistente.atendimento.relatorios;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.atendimento.agenda.IndicadoresDaAgendaOut;

/**
 * O que um relatório guarda e mostra (spec R, D4 e D12): a lista fechada de chaves, só números, datas e o texto fixo do marco. Nada de nome, telefone, procedimento
 * nem trecho de conversa: nenhum campo aqui carrega texto de contato, e a consulta que alimenta o relatório nunca lê o texto das mensagens. {@code retomadas} e
 * {@code proximosPassos} são {@code null} quando o bloco da "atendimento que vende" não os fornece (a tela esconde o bloco). {@code conta_em_reais} e o seu motivo só existem no dia 20 e na prévia
 * (spec R, R3, D7), e só com a chave ligada: nos outros tipos as duas chaves nem aparecem; sem o valor médio ou sem a V, a conta é {@code null} (a chave some) e o motivo diz por quê.
 */
@JsonPropertyOrder({"desde", "ate", "dias", "abertura", "numeros", "retomadas", "proximos_passos", "mapa_hora", "conta_em_reais",
		"conta_em_reais_motivo", "agenda"})
public record ConteudoDoRelatorio(String desde, String ate, int dias, @Nullable String abertura, Numeros numeros, @Nullable Retomadas retomadas,
		@JsonProperty("proximos_passos") @Nullable ProximosPassos proximosPassos, @JsonProperty("mapa_hora") List<List<Integer>> mapaHora,
		@JsonProperty("conta_em_reais") @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable ContaEmReais contaEmReais,
		@JsonProperty("conta_em_reais_motivo") @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable String contaEmReaisMotivo,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Nullable AgendaDoRelatorio agenda) {

	/**
	 * O bloco "Agenda" (spec AG8, DG8.5): marcados por origem, os marcados pela IA fora do horário, faltas e taxa e os horários recuperados pela lista de espera. Só existe quando a função da agenda
	 * estava ligada no mês; sem ele a chave nem aparece e o relatório é o de sempre. Só números.
	 */
	public record AgendaDoRelatorio(IndicadoresDaAgendaOut.PorOrigem marcados,
			@JsonProperty("fora_do_horario") IndicadoresDaAgendaOut.ForaDoHorario foraDoHorario,
			IndicadoresDaAgendaOut.Faltas faltas, @JsonProperty("recuperados_pela_espera") long recuperadosPelaEspera) {
	}

	/** Por que o bloco da conta em reais não vem (spec R, R3, D7): a clínica ainda não informou o valor médio, ou não há como contar avaliações (sem a spec V). */
	public static final String SEM_VALOR_MEDIO = "sem_valor_medio";
	public static final String SEM_PROXIMO_PASSO = "sem_proximo_passo";

	/** Os números do período, os mesmos de {@code GET /api/atendimento/indicadores}. */
	@JsonPropertyOrder({"atendidas", "fora_do_horario", "fora_do_horario_respondidas", "primeira_resposta_mediana_s", "passadas_para_a_equipe",
			"contatos_novos"})
	public record Numeros(long atendidas, @JsonProperty("fora_do_horario") long foraDoHorario,
			@JsonProperty("fora_do_horario_respondidas") long foraDoHorarioRespondidas,
			@JsonProperty("primeira_resposta_mediana_s") @Nullable Double primeiraRespostaMedianaS,
			@JsonProperty("passadas_para_a_equipe") long passadasParaAEquipe, @JsonProperty("contatos_novos") long contatosNovos) {
	}

	/** O "voltaram depois de sumir": retomadas enviadas e quantas o contato respondeu. */
	public record Retomadas(long enviadas, long responderam) {
	}

	/** As "avaliações marcadas": próximos passos pré-agendados e marcados. */
	public record ProximosPassos(@JsonProperty("pre_agendados") long preAgendados, long marcados) {
	}

	/**
	 * A conta em reais do dia 20 e da prévia (spec R, D7): {@code avaliacoes} (marcadas e pré-agendadas) × o valor médio que a clínica informou, em centavos inteiros,
	 * mais as conversas respondidas fora do horário. É uma estimativa com o valor informado, nunca o faturamento. O valor usado fica guardado no relatório emitido.
	 */
	@JsonPropertyOrder({"avaliacoes", "valor_medio_centavos", "total_centavos", "fora_do_horario"})
	public record ContaEmReais(long avaliacoes, @JsonProperty("valor_medio_centavos") long valorMedioCentavos,
			@JsonProperty("total_centavos") long totalCentavos,
			@JsonProperty("fora_do_horario") long foraDoHorario) {
	}
}
