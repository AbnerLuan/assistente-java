package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * A caixa de saída dos efeitos de um evento da agenda (AG4, DG4.7): cada efeito reserva {@code (evento, tipo)} antes de enviar, e só quem reservou envia (garantia 6). Não confere o portão: o
 * evento já aconteceu; quem decide se o efeito ainda vale é quem chama. O texto do que se envia nunca passa por aqui.
 */
public interface EnviosDaAgenda {

	/** Os tipos de envio de {@code agenda_envio}: o aviso à equipe, a mensagem ao contato (aprovado, expirado, resposta da recuperação) e a marca de "efeitos aplicados". */
	String AVISO_DA_EQUIPE = "aviso_da_equipe";
	String APROVADO = "aprovado";
	String EXPIRADO = "expirado";
	String RESPOSTA_DA_AGENDA = "resposta_da_agenda";
	String EFEITOS_APLICADOS = "efeitos_aplicados";
	/** A confirmação da véspera e o lembrete do dia (AG5): a chave é {@code (compromisso, tipo, início)}, não o evento. */
	String CONFIRMACAO = "confirmacao";
	String LEMBRETE = "lembrete";
	/** O aviso à equipe de que o teto de mensagens do dia impediu a mensagem ao contato (tipo próprio: não colide com o aviso do evento). */
	String AVISO_DO_LIMITE = "aviso_do_limite";

	/** Reserva o efeito: o id da reserva se foi esta chamada que reservou; vazio se já estava reservado (outra chamada, ou antes de uma queda: nunca se reenvia). */
	Optional<Long> reservar(long eventoId, long numeroId, String tipo);

	/** O desfecho da reserva: {@code enviada}, {@code falhou}, {@code incerta} ou {@code pulada}. */
	void concluir(long reservaId, String estado, @Nullable String waMsgId);

	Optional<EventoDaAgenda> evento(long eventoId);

	/** O último evento gravado do compromisso. */
	Optional<Long> ultimoEventoDoCompromisso(long compromissoId);

	/** O último evento do compromisso da conversa criado pela mensagem {@code waMsgId} (a marcação da IA que a recuperação procura quando o {@code agenda_json} não chegou a ser gravado); só vale a criada a partir de {@code desde} (o início do pedido: a marcação de outro pedido não é deste). */
	Optional<Long> ultimoEventoDaMarcacao(long conversaId, String waMsgId, Instant desde);

	/** Reserva a confirmação ou o lembrete do compromisso para o início dado: o id se foi esta chamada, vazio se a chave já estava (nunca se reenvia, garantia 6). */
	Optional<Long> reservarDoCompromisso(long compromissoId, long numeroId, String tipo, Instant referenciaInicio);

	/** Registra a mensagem do compromisso como {@code pulada} com o motivo em código; falso se a chave já tinha linha. */
	boolean registrarPulado(long compromissoId, long numeroId, String tipo, Instant referenciaInicio, String motivo);

	/** O mesmo, com o instante em que o pulo vale (o do fechamento que não rodou): o aviso do dia agrupa os pulos por esse instante. */
	boolean registrarPulado(long compromissoId, long numeroId, String tipo, Instant referenciaInicio, String motivo, Instant quando);

	/** O desfecho da reserva do compromisso, com o motivo se pulou. */
	void concluirDoCompromisso(long reservaId, String estado, @Nullable String waMsgId, @Nullable String motivo);

	/** As reservas da confirmação e do lembrete ainda {@code reservada} (mais velhas que {@code antes}; todas se nulo) viram {@code incerta}: devolve quantas. */
	int marcarIncertos(@Nullable Instant antes);

	/** O número reservou alguma mensagem ativa ao contato desde {@code desde} (o espaçamento compartilhado, DG5.3)? */
	boolean enviouDesde(long numeroId, Instant desde);

	/** O espaçamento e a pausa por falhas do número. */
	RitmoDoEnvio ritmoDoNumero(long numeroId);

	/** Depois de um envio do número: o próximo só em {@code proximo}; {@code pausaApos} falhas seguidas o pausam até {@code pausadoAte}. */
	void registrarDesfechoDoNumero(long numeroId, boolean ok, Instant proximo, int pausaApos, Instant pausadoAte);

	/** Reivindica a vez do número de uma vez só: marca {@code proximo} como o próximo envio se o número não esperava um para depois de {@code agora}; falso para o laço que chegou depois. */
	boolean reivindicarVez(long numeroId, Instant agora, Instant proximo);

	/** Devolve a vez reivindicada e não usada ({@code proximo} é o que foi marcado); não mexe se outro envio já remarcou. */
	void devolverVez(long numeroId, Instant proximo);

	/** Reserva o aviso do dia ({@code sem_confirmacao}, {@code teto}): verdadeiro só para quem reservou (uma vez por dia por número). */
	boolean reservarAvisoDoDia(long numeroId, java.time.LocalDate dia, String tipo);

	/** Solta a reserva do aviso do dia: o envio falhou (nada saiu) e a próxima volta tenta de novo. Aviso {@code incerta} não se solta (pode ter saído). */
	void liberarAvisoDoDia(long numeroId, java.time.LocalDate dia, String tipo);

	/** Quantas mensagens ao contato o número já reservou desde {@code desde} (o teto por número e dia, D11); não conta o aviso à equipe nem a marca de efeitos. */
	int mensagensAoContatoDesde(long numeroId, Instant desde);

	/** Os eventos de compromisso com conversa, desde {@code desde}, que ainda não têm a marca de efeitos aplicados (a queda entre o commit e o ouvinte), com id maior que {@code depoisDe}, por id: quem pagina não fica preso nos que esperam a janela. */
	List<Long> semEfeitosAplicados(Instant desde, long depoisDe, int limite);
}
