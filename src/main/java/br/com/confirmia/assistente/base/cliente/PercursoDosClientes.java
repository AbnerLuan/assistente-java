package br.com.confirmia.assistente.base.cliente;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O percurso dos clientes das tarefas de fundo (spec F3, F3a, D2 e D3): toda tarefa pede a lista aqui e roda cada unidade de trabalho no contexto do
 * seu cliente ({@link ContextoDoCliente#executar}). A exceção de um cliente vira um {@code ERROR} com o nome da tarefa e o id do cliente (nunca o nome
 * nem dado dele) e o percurso segue para o próximo; {@link CancellationException} e interrupção não são engolidas (o desligamento continua parando o
 * laço). A lista vem de {@code clientes_do_percurso()} (V7, {@code SECURITY DEFINER}: a aplicação só vê a própria linha de {@code cliente}) e é lida a
 * cada chamada: cliente novo entra na volta seguinte, sem reiniciar e sem lista em memória (decisão 2).
 */
@Component
public final class PercursoDosClientes {

	private static final Logger log = LoggerFactory.getLogger(PercursoDosClientes.class);

	/** Quais clientes a tarefa percorre (D3): as que enviam, chamam IA ou falam com a Evolution, só os ativos; retenção e expurgo, todos. */
	public enum Alcance {
		ATIVOS, TODOS
	}

	/** Quantos clientes a volta tratou e em quantos a unidade de trabalho falhou. */
	public record Resultado(int tratados, int falhas) {
	}

	private record Linha(long id, String situacao) {
	}

	/** Uma tarefa que falha em toda volta (a cada 2 s) não pode inundar o log: pilha na 1ª falha e, depois, uma linha por intervalo com a contagem. */
	private static final Duration INTERVALO_DO_AVISO = Duration.ofMinutes(10);

	private record Falhando(Instant ultimoAviso, int suprimidas) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	/**
	 * A falha em curso de cada (tarefa, cliente), só para limitar o log (decisão 2: em memória por instância, inofensivo com duas: cada uma só loga
	 * menos; nada do trabalho depende dele).
	 */
	private final ConcurrentHashMap<String, Falhando> falhando = new ConcurrentHashMap<>();

	PercursoDosClientes(JdbcClient jdbc) {
		this(jdbc, Clock.systemUTC());
	}

	@Autowired
	PercursoDosClientes(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * A exceção só com tipos e pilhas, também na cadeia de causas: a mensagem de uma exceção (a de SQL traz {@code Detail: Key (...)=(...)}) pode trazer
	 * dado do cliente e não vai para o log (garantia 4).
	 */
	public static Throwable semMensagem(Throwable erro) {
		return semMensagem(erro, 0);
	}

	private static Throwable semMensagem(Throwable erro, int nivel) {
		Throwable causa = erro.getCause();
		var limpa = new RuntimeException(erro.getClass().getName(), causa != null && nivel < 5 ? semMensagem(causa, nivel + 1) : null);
		limpa.setStackTrace(erro.getStackTrace());
		return limpa;
	}

	/** Os clientes do alcance, em ordem de id, lidos agora (sem cliente na conexão: a função não depende dele). */
	public List<IdDoCliente> clientes(Alcance alcance) {
		List<Linha> linhas = ContextoDoCliente.global(() -> jdbc.sql("SELECT id, situacao FROM clientes_do_percurso() ORDER BY id")
				.query((rs, i) -> new Linha(rs.getLong(1), rs.getString(2))).list());
		return linhas.stream().filter(l -> alcance == Alcance.TODOS || "ativo".equals(l.situacao())).map(l -> new IdDoCliente(l.id())).toList();
	}

	/** Roda a unidade de trabalho em cada cliente do alcance; uma que falha não impede as seguintes. */
	public Resultado paraCada(Alcance alcance, String tarefa, Consumer<IdDoCliente> trabalho) {
		int tratados = 0;
		int falhas = 0;
		for (IdDoCliente cliente : clientes(alcance)) {
			if (Thread.currentThread().isInterrupted()) {
				// O desligamento: uma unidade que devolve a flag e volta não deixa o percurso seguir para o próximo cliente
				throw new CancellationException("tarefa " + tarefa + " interrompida");
			}
			String chave = tarefa + "/" + cliente;
			try {
				ContextoDoCliente.executar(cliente, () -> trabalho.accept(cliente));
				tratados++;
				if (falhando.remove(chave) != null) {
					log.info("Tarefa {}: cliente {} recuperado", tarefa, cliente);
				}
			}
			catch (CancellationException cancelada) {
				throw cancelada;
			}
			catch (RuntimeException erro) {
				if (Thread.currentThread().isInterrupted()) {
					throw new CancellationException("tarefa " + tarefa + " interrompida");
				}
				falhas++;
				avisar(chave, tarefa, cliente, erro);
			}
		}
		return new Resultado(tratados, falhas);
	}

	private void avisar(String chave, String tarefa, IdDoCliente cliente, RuntimeException erro) {
		Instant agora = relogio.instant();
		Falhando antes = falhando.get(chave);
		if (antes == null) {
			falhando.put(chave, new Falhando(agora, 0));
			log.error("Tarefa {}: falha no cliente {}; o percurso segue", tarefa, cliente, semMensagem(erro));
		}
		else if (!agora.isBefore(antes.ultimoAviso().plus(INTERVALO_DO_AVISO))) {
			falhando.put(chave, new Falhando(agora, 0));
			log.error("Tarefa {}: falha no cliente {} (segue falhando: {} falha(s) desde o último aviso; {})", tarefa, cliente, antes.suprimidas() + 1,
					erro.getClass().getName());
		}
		else {
			falhando.put(chave, new Falhando(antes.ultimoAviso(), antes.suprimidas() + 1));
		}
	}
}
