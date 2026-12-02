package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * As leituras da agenda (AG2 e AG3). Recusam com {@code agenda_desligada} se o portão está fechado. As datas são as do fuso da agenda; os períodos são inclusivos nas duas pontas.
 */
public interface ConsultasDaAgenda {

	/** A configuração da agenda do cliente (a criada pelo padrão; sem ela, a de menor id). {@code nao_encontrado} se o cliente não tem agenda. */
	VisaoDaConfiguracao configuracao();

	/** A agenda do cliente, sem recursos nem serviços (o fuso e as regras): {@code nao_encontrado} se o cliente não tem agenda. */
	Agenda agenda();

	/** O compromisso e o nome do serviço dele; {@code nao_encontrado} se não existe (ou é de outro cliente). */
	CompromissoVisto compromisso(long id);

	/** Os compromissos que tocam o período, por horário; {@code recursoId} limita aos que ocupam o recurso; os cancelados só com {@code comCancelados}. */
	List<CompromissoVisto> compromissos(LocalDate de, LocalDate ate, @Nullable Long recursoId, boolean comCancelados);

	/** Os próximos compromissos da conversa (início de agora em diante, não cancelados, até 5). {@code nao_encontrado} se a conversa não é de um número apontado para a agenda. */
	List<CompromissoVisto> compromissosDaConversa(long conversaId);

	/** A conversa existe e o número dela aponta para a agenda do cliente? */
	boolean conversaDaAgenda(long conversaId);

	/** Os bloqueios que tocam o período. */
	List<Bloqueio> bloqueios(LocalDate de, LocalDate ate);

	/** A prévia da marcação (ou da mudança de horário de {@code compromissoMovido}): não grava. */
	Previa previa(PedidoDeMarcacao pedido, @Nullable Long compromissoMovido);

	/** Os compromissos não cancelados dos recursos afetados no período do bloqueio (o que a tela avisa antes de gravar). */
	List<CompromissoVisto> previaDoBloqueio(PedidoDeBloqueio pedido);

	/** Os ids dos recursos desativados que ainda têm compromisso (não cancelado) de 31 dias atrás em diante: a grade os mantém, marcados como inativos. */
	List<Long> recursosInativosComCompromisso();

	/** Os números da agenda no Início. */
	ResumoDeHoje hoje();

	/** Os serviços ativos da agenda do cliente para o contexto da IA (AG4, DG4.10), por nome. */
	List<ServicoParaIa> servicosParaIa();

	/** Os dias de {@code de} a {@code ate} (no fuso da agenda) sem expediente nenhum: feriado ou dia da semana sem faixa. */
	Set<LocalDate> diasSemExpediente(LocalDate de, LocalDate ate);

	/** Quantos compromissos da conversa terminaram em falta com início a partir de {@code desde} (AG4, DG4.13). */
	int faltasDaConversa(long conversaId, Instant desde);

	/** Os números que apontam para a agenda (AG5), por id. */
	List<Long> numerosDaAgenda(long agendaId);

	/**
	 * Os compromissos {@code marcado} que começam no {@code dia} (no fuso da agenda), ainda sem confirmação reservada para o início atual e criados ou remarcados há 24 h ou mais do início
	 * (AG5, DG5.4), pelo início. Quem decide se a confirmação está ligada é quem chama.
	 */
	List<Compromisso> paraConfirmar(long agendaId, LocalDate dia);

	/** Os compromissos {@code marcado} ou {@code confirmado} que começam depois de {@code de} e até {@code ate}, ainda sem lembrete reservado para o início atual (AG5, DG5.5), pelo início. */
	List<Compromisso> paraLembrar(long agendaId, Instant de, Instant ate);

	/** Os compromissos {@code marcado} do {@code dia} que receberam a confirmação do início atual e não confirmaram, com o nome do serviço (AG5, DG5.8), pelo início. */
	List<CompromissoVisto> semConfirmacao(long agendaId, LocalDate dia);

	/**
	 * As confirmações do número que ficaram {@code pulada} no fechamento da janela do {@code dia} (no fuso da agenda), de compromissos {@code marcado} que ainda começam depois de
	 * {@code inicioApos}, com o nome do serviço e o motivo (AG5, DG5.8): a base do aviso à equipe, pelo início.
	 */
	List<ConfirmacaoPulada> confirmacoesPuladas(long agendaId, long numeroId, LocalDate dia, Instant inicioApos);

	/** Quando a confirmação do início atual de cada compromisso foi pedida; só os que foram (o bloco {@code <agenda>} da IA, AG5 DG5.9). */
	java.util.Map<Long, Instant> confirmacoesPedidas(java.util.Collection<Long> compromissoIds);

	/** O relatório de faltas do período (datas no fuso da agenda, inclusivas) (AG5, DG5.12). */
	RelatorioDeFaltas faltas(long agendaId, LocalDate de, LocalDate ate);

	/** Quantas faltas cada conversa teve com início a partir de {@code desde} (os últimos 12 meses no cartão do compromisso, AG5 DG5.12); só as que têm alguma. */
	java.util.Map<Long, Integer> faltasPorConversa(java.util.Collection<Long> conversaIds, Instant desde);

	/**
	 * Quantos horários a lista de espera recuperou no período (AG6, DG6.10; datas no fuso da agenda, inclusivas): os compromissos que nasceram de uma oferta, foram aprovados (marcados) no
	 * período e ainda valem (marcado, confirmado, atendido ou faltou). Os que expiraram ou foram cancelados antes de marcar não contam.
	 */
	int recuperadosPelaEspera(LocalDate de, LocalDate ate);

	/** O texto do horário como a oferta o escreve ("quinta, 12/12, às 15:00, com Carla"), no fuso da agenda; o profissional só entra com mais de um ativo (DA14). */
	String textoDoHorario(Instant inicio, @Nullable String profissional);

	/** O profissional do compromisso para o texto da mensagem ao contato: só com mais de um profissional ativo (DA14); nulo senão (AG5, DG5.11). */
	@Nullable
	String profissionalParaOTexto(Compromisso compromisso);

	/** O mesmo, para um compromisso: o profissional dele é o recurso do tipo profissional que o ocupa. */
	String textoDoCompromisso(Compromisso compromisso);

	/**
	 * Os vãos livres do dia (no fuso da agenda) de cada profissional ativo (AG7, DG7.9): dentro do expediente dele (o da agenda, se ele não tem o seu), sem compromisso (pendente, marcado ou confirmado) nem bloqueio, de
	 * pelo menos a menor duração de serviço ativo (30 min sem serviço) e a partir de agora; por início e, no empate, pelo nome. Dia sem expediente: vazio.
	 */
	List<VaoLivre> vaosLivres(LocalDate dia);
}
