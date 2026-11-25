package br.com.confirmia.assistente.numeros.conexao;

import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.numeros.NumerosProperties;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import jakarta.annotation.PreDestroy;

/**
 * As duas tarefas de fundo dos Números: a sincronização do webhook dos números ativos logo depois da subida (sem segurá-la) e o laço da
 * verificação periódica, cada uma numa thread virtual. {@code assistente.numeros.tarefas-de-fundo=false} desliga as duas (nos testes).
 */
@Component
@EnableConfigurationProperties(NumerosProperties.class)
public class TarefasDeFundo {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	private final boolean ligadas;
	private final RepositorioDeNumeros repositorio;
	private final MaquinaDeConexao maquina;
	private final WebhookDosNumeros webhook;
	private final VerificacaoDosNumeros verificacao;
	private final PercursoDosClientes percurso;
	private volatile Thread laco;

	TarefasDeFundo(NumerosProperties propriedades, RepositorioDeNumeros repositorio,
			MaquinaDeConexao maquina, WebhookDosNumeros webhook, VerificacaoDosNumeros verificacao, PercursoDosClientes percurso) {
		this.ligadas = propriedades.tarefasDeFundo();
		this.repositorio = repositorio;
		this.maquina = maquina;
		this.webhook = webhook;
		this.verificacao = verificacao;
		this.percurso = percurso;
	}

	public boolean ativas() {
		return ligadas;
	}

	public boolean verificacaoAgendada() {
		Thread t = laco;
		return ligadas && t != null && t.isAlive();
	}

	@EventListener(ApplicationReadyEvent.class)
	void iniciar() {
		if (!ligadas) {
			return;
		}
		sincronizacaoDaSubida();
		// O laço fica fora de qualquer contexto: a espera não segura cliente, e cada volta percorre os ativos (F3, D8)
		laco = Thread.ofVirtual().name("verificacao-dos-numeros").start(() -> {
			try {
				verificacao.laco(d -> Thread.sleep(d));
			}
			catch (InterruptedException | java.util.concurrent.CancellationException e) {
				Thread.currentThread().interrupt();
			}
		});
	}

	@PreDestroy
	void parar() {
		Thread t = laco;
		if (t != null) {
			t.interrupt();
		}
	}

	/**
	 * sincronizar_todos: o webhook de cada número ativo do perfil, por principal DESC e id, numa thread virtual. A
	 * Evolution fora do ar não impede a subida. Com a chave desligada, devolve um future completo, sem pedido.
	 */
	public CompletableFuture<Void> sincronizacaoDaSubida() {
		if (!ligadas) {
			return CompletableFuture.completedFuture(null);
		}
		var futuro = new CompletableFuture<Void>();
		Thread.ofVirtual().name("sincronizacao-da-subida").start(() -> {
			try {
				percurso.paraCada(Alcance.ATIVOS, "sincronização do webhook na subida", cliente -> sincronizarTodos());
			}
			catch (RuntimeException erro) {
				// Ao listar os clientes: sem isto a exceção iria só para o stderr da thread
				log.error("Falha na sincronização do webhook na subida (ao listar os clientes)",
						br.com.confirmia.assistente.base.cliente.PercursoDosClientes.semMensagem(erro));
			}
			finally {
				futuro.complete(null);
			}
		});
		return futuro;
	}

	private void sincronizarTodos() {
		// Falha ao listar sobe para o percurso, que loga com a tarefa e o id do cliente e segue para o próximo
		java.util.List<Numero> numeros = repositorio.listar().stream().filter(Numero::ativo).toList();
		for (Numero numero : numeros) {
			if (!maquina.doPerfil(numero.instancia(), "sincronizar o webhook na subida")) {
				continue;
			}
			try {
				webhook.sincronizar(numero.instancia());
			}
			catch (Exception e) {
				log.error("Webhook da instância {} não sincronizado: {}", numero.instancia(), e.getClass().getSimpleName());
			}
		}
	}
}
