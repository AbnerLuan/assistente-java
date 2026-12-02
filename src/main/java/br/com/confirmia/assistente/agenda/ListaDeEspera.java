package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * A lista de espera da agenda (AG6): quem não achou horário entra (pela IA, pelo painel ou pelo grupo) e, quando um horário que lhe serve abre, recebe a oferta, uma pessoa por vez, com o
 * horário segurado enquanto decide (a oferta é um compromisso pendente, DG6.1). Todas recusam com {@code agenda_desligada} se o portão fecha. Os erros são {@link ErroDaAgenda}.
 */
public interface ListaDeEspera {

	/** A chave de idempotência do pendente da oferta ({@code espera:<entrada>:<início>}): quem a tem é uma oferta, não uma marcação da pessoa. */
	String PREFIXO_DA_OFERTA = "espera:";

	/** O compromisso nasceu de uma oferta da lista de espera. */
	static boolean ehOferta(Compromisso c) {
		return c.waMsgId() != null && c.waMsgId().startsWith(PREFIXO_DA_OFERTA);
	}

	/** Entra na lista. {@code lista_de_espera_desligada} se a agenda não a tem; {@code nao_encontrado} (serviço, conversa); {@code recurso_invalido}; {@code ja_na_lista} (a conversa já espera este serviço). */
	Entrada entrar(PedidoDeEspera pedido);

	/** Sai da lista (a pedido: da pessoa ou da equipe). Uma oferta em aberto é cancelada e o horário volta a quem esperava; sai de entrada já encerrada: {@code nao_encontrado}. */
	void sair(long esperaId, Autor autor);

	/** A entrada aberta (ativa ou ofertada) da conversa para o serviço. */
	Optional<Entrada> daConversa(long conversaId, long servicoId);

	/** As entradas abertas (ativas e ofertadas) da agenda, na ordem de chegada. */
	List<Entrada> ativas(long agendaId);

	/** As vagas ainda não processadas, na ordem em que abriram. */
	List<Vaga> vagasPendentes(int limite);

	/** Processa a vaga sem filtro: a oferta criada, se alguém serve. */
	default Optional<Oferta> ofertar(long vagaId, Instant agora) {
		return ofertar(vagaId, agora, FiltroDaOferta.TODOS).oferta();
	}

	/**
	 * Processa a vaga: acha a primeira entrada da ordem de chegada que serve (DG6.3) e cria a oferta (o pendente que segura o horário). Marca a vaga como processada quando ninguém mais serve ou o
	 * horário saiu do alcance; com oferta criada ou adiada pelos freios ela fica para a próxima volta.
	 */
	ResultadoDaOferta ofertar(long vagaId, Instant agora, FiltroDaOferta filtro);

	/** A lista foi desligada: as vagas ainda pendentes viram processadas (sem oferta), para a retenção limpar. Devolve quantas. */
	int descartarVagas(Instant agora);

	/** As entradas ativas com {@code valido_ate} antes de {@code hoje} viram {@code expirada}: devolve quantas. */
	int vencerEntradas(LocalDate hoje);

	/**
	 * Põe em ordem o que o tempo e as quedas deixaram: entrada com oferta cancelada ou vencida volta a ativa; com o compromisso já marcado, vira atendida; a que a conversa atendeu por outro
	 * caminho vira atendida; a oferta cujo envio nunca foi reservado há mais de 5 minutos é cancelada (nunca se segura horário com mensagem parada). Devolve quantas entradas mudaram.
	 */
	int reconciliar(Instant agora);

	/** A oferta aberta (compromisso ainda pendente) da conversa para o serviço naquele início; vazio se não há (ou já venceu). */
	Optional<Oferta> ofertaAberta(long conversaId, long servicoId, Instant inicio);

	/** O "sim" à oferta: sem {@code sugere}, aprova o pendente (o mesmo compromisso passa a marcado) e a entrada vira atendida; com {@code sugere}, o pendente fica e vale pelo prazo da agenda. */
	Compromisso aceitar(Oferta oferta, boolean sugere, Autor autor);

	/** Os pendentes de oferta da conversa e até quando cada um vale: o bloco {@code <agenda>} da IA os marca. */
	Map<Long, Instant> ofertasDaConversa(long conversaId);

	/** A oferta não vai mais ser feita (a mensagem não pôde sair): o pendente é cancelado, o horário volta à fila e a entrada volta a ativa. Nunca se segura horário com mensagem parada. */
	void desfazerOferta(Oferta oferta);

	// --- o envio da mensagem da oferta (a chave é a entrada e o início ofertado, garantia 6) ---

	/** Reserva a mensagem da oferta pelo número: o id se foi esta chamada, vazio se já estava reservada (nunca se reenvia). */
	Optional<Long> reservarEnvio(Oferta oferta, long numeroId);

	/** O desfecho da reserva: {@code enviada}, {@code falhou} ou {@code incerta}. */
	void concluirEnvio(long reservaId, String estado, @Nullable String waMsgId);

	/** As reservas ainda {@code reservada} e mais velhas que {@code antes} (todas, se nulo) viram {@code incerta}: o processo caiu depois da reserva e pode ter saído. */
	int marcarEnviosIncertos(@Nullable Instant antes);
}
