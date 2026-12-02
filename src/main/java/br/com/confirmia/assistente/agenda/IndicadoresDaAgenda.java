package br.com.confirmia.assistente.agenda;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Os indicadores da agenda (AG8, DG8.3). As datas são as do fuso de cada agenda e o período é inclusivo nas duas pontas (como o das leituras do calendário). Não exige o portão: quem mostra ao
 * cliente confere a função antes (o relatório mensal também lê um mês em que ela já esteve ligada). A regra de "fora do horário" vem de quem chama, para a agenda não depender do atendimento.
 */
public interface IndicadoresDaAgenda {

	/** Os indicadores da agenda {@code agendaId} ({@code nao_encontrado} se não existe), ou de todas as do cliente, somados, se for nulo. */
	Indicadores calcular(@Nullable Long agendaId, LocalDate de, LocalDate ate, ForaDoHorario regra);

	/** Alguma agenda do cliente tem evento a partir de {@code de} (instante do começo do dia, no fuso de cada agenda) e até {@code ate} inclusive? Para o relatório decidir se mostra o bloco. */
	boolean temMovimento(LocalDate de, LocalDate ate);

	/** Quantas mensagens ativas da agenda (confirmação, lembrete, oferta, aviso...) foram reservadas no período, por tipo e estado; sem as respostas à mensagem do contato e sem os marcadores de efeito. */
	List<EnvioDoPeriodo> enviosAtivos(LocalDate de, LocalDate ate);

	/** Um tipo e um estado de envio ativo, e quantos. */
	record EnvioDoPeriodo(String tipo, String estado, long quantos) {
	}
}
