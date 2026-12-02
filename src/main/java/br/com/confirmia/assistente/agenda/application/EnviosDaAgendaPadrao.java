package br.com.confirmia.assistente.agenda.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.EventoDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** A caixa de saída dos efeitos (AG4): só repassa ao repositório; cada chamada é uma instrução, e a reserva é o índice único do banco. */
@Component
@NoPerfilAtendimento
public class EnviosDaAgendaPadrao implements EnviosDaAgenda {

	private final RepositorioDaAgenda repositorio;
	private final Clock relogio;
	private final TransactionTemplate transacao;

	public EnviosDaAgendaPadrao(RepositorioDaAgenda repositorio, Clock relogio, TransactionTemplate transacao) {
		this.transacao = transacao;
		this.repositorio = repositorio;
		this.relogio = relogio;
	}

	@Override
	public Optional<Long> reservar(long eventoId, long numeroId, String tipo) {
		return repositorio.reservarEnvio(eventoId, numeroId, tipo, relogio.instant());
	}

	@Override
	public void concluir(long reservaId, String estado, @Nullable String waMsgId) {
		repositorio.concluirEnvio(reservaId, estado, waMsgId, relogio.instant());
	}

	@Override
	public Optional<EventoDaAgenda> evento(long eventoId) {
		// Uma transação só: ler o compromisso consulta os recursos com o resultado aberto, e o pool é de uma conexão
		return Objects.requireNonNull(transacao.execute(status -> repositorio.evento(eventoId)));
	}

	@Override
	public Optional<Long> ultimoEventoDoCompromisso(long compromissoId) {
		return repositorio.ultimoEventoDoCompromisso(compromissoId);
	}

	@Override
	public Optional<Long> ultimoEventoDaMarcacao(long conversaId, String waMsgId) {
		return Objects.requireNonNull(transacao
				.execute(status -> repositorio.compromissoPorMensagem(conversaId, waMsgId).flatMap(c -> repositorio.ultimoEventoDoCompromisso(c.id()))));
	}

	@Override
	public int mensagensAoContatoDesde(long numeroId, Instant desde) {
		return repositorio.mensagensAoContatoDesde(numeroId, desde);
	}

	@Override
	public List<Long> semEfeitosAplicados(Instant desde, int limite) {
		return repositorio.eventosSemEfeitos(desde, limite);
	}
}
