package br.com.confirmia.assistente.base.cliente;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

	private final JdbcClient jdbc;

	PercursoDosClientes(JdbcClient jdbc) {
		this.jdbc = jdbc;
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
			try {
				ContextoDoCliente.executar(cliente, () -> trabalho.accept(cliente));
				tratados++;
			}
			catch (CancellationException cancelada) {
				throw cancelada;
			}
			catch (RuntimeException erro) {
				if (Thread.currentThread().isInterrupted()) {
					throw new CancellationException("tarefa " + tarefa + " interrompida");
				}
				falhas++;
				// Só o tipo e a pilha: a mensagem de uma exceção pode trazer dado do cliente
				var limpa = new RuntimeException(erro.getClass().getName());
				limpa.setStackTrace(erro.getStackTrace());
				log.error("Tarefa {}: falha no cliente {}; o percurso segue", tarefa, cliente, limpa);
			}
		}
		return new Resultado(tratados, falhas);
	}
}
