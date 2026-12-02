package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A queda no meio de um comando do grupo (AG7, DG7.3, escopo 5, CAG7.12): na subida, o comando com a resposta {@code enviando} não é refeito (só ganha o desfecho {@code erro} e é concluído); o que ainda
 * não tem resposta e foi criado há menos de {@value #RECUPERAR_ATE_MIN} min recebe a resposta fixa de falha, uma vez (a reserva da resposta vale); mais antigo, é só concluído. O modelo nunca é chamado de novo.
 */
@Component
@NoPerfilAtendimento
public class RecuperacaoDosComandosDoGrupo {

	private static final Logger log = LoggerFactory.getLogger(RecuperacaoDosComandosDoGrupo.class);
	static final int RECUPERAR_ATE_MIN = 60;

	private final PercursoDosClientes percurso;
	private final RepositorioDeComandos comandos;
	private final AgendaPeloGrupo agendaPeloGrupo;
	private final Clock relogio;

	RecuperacaoDosComandosDoGrupo(PercursoDosClientes percurso, RepositorioDeComandos comandos, AgendaPeloGrupo agendaPeloGrupo, Clock relogio) {
		this.percurso = percurso;
		this.comandos = comandos;
		this.agendaPeloGrupo = agendaPeloGrupo;
		this.relogio = relogio;
	}

	public int recuperarEmCadaCliente(Instant subida) {
		var total = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: recuperação dos comandos do grupo", cliente -> total.addAndGet(recuperar(subida)));
		return total.get();
	}

	/** No cliente do contexto: devolve quantos comandos em aberto, abertos antes de {@code subida} (o instante em que esta instância subiu; nunca um em curso), encontrou. */
	public int recuperar(Instant subida) {
		var recente = relogio.instant().minus(Duration.ofMinutes(RECUPERAR_ATE_MIN));
		int n = 0;
		for (var c : comandos.abertos(subida)) {
			n++;
			try {
				if (c.resposta() == null && c.criadoEm().isAfter(recente)) {
					agendaPeloGrupo.falharDaRecuperacao(c.id(), c.numeroId(), c.grupoJid());
				}
				else {
					comandos.concluir(c.id(), "erro", 0, 0, relogio.instant());
				}
			}
			catch (CancellationException parando) {
				throw parando;
			}
			catch (RuntimeException falha) {
				log.error("Agenda: falha ao recuperar o comando {} do grupo ({})", c.id(), falha.getClass().getSimpleName());
			}
		}
		if (n > 0) {
			log.warn("Agenda: {} comando(s) do grupo interrompido(s) pela queda: o modelo não é chamado de novo", n);
		}
		return n;
	}
}
