package br.com.confirmia.assistente.atendimento.relatorios;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * O que um relatório guarda e mostra (spec R, D4 e D12): a lista fechada de chaves, só números, datas e o texto fixo do marco. Nada de nome, telefone, procedimento
 * nem trecho de conversa: nenhum campo aqui carrega texto de contato, e a consulta que alimenta o relatório nunca lê o texto das mensagens. {@code retomadas} e
 * {@code proximosPassos} são {@code null} quando o bloco da "atendimento que vende" não os fornece (a tela esconde o bloco).
 */
@JsonPropertyOrder({"desde", "ate", "dias", "abertura", "numeros", "retomadas", "proximos_passos", "mapa_hora"})
public record ConteudoDoRelatorio(String desde, String ate, int dias, @Nullable String abertura, Numeros numeros, @Nullable Retomadas retomadas,
		@JsonProperty("proximos_passos") @Nullable ProximosPassos proximosPassos, @JsonProperty("mapa_hora") List<List<Integer>> mapaHora) {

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
}
