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

	/** Quantas mensagens ao contato o número já reservou desde {@code desde} (o teto por número e dia, D11); não conta o aviso à equipe nem a marca de efeitos. */
	int mensagensAoContatoDesde(long numeroId, Instant desde);

	/** Os eventos de compromisso com conversa, desde {@code desde}, que ainda não têm a marca de efeitos aplicados (a queda entre o commit e o ouvinte), com id maior que {@code depoisDe}, por id: quem pagina não fica preso nos que esperam a janela. */
	List<Long> semEfeitosAplicados(Instant desde, long depoisDe, int limite);
}
