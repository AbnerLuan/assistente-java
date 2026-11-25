package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O estado em memória do agendador (agendador.py:62-83, spec 12b D5), com monitor: as conversas com tarefa neste processo (ocupam uma
 * vaga até a tarefa terminar), as tarefas, as que estão enviando ao cliente (o desligamento espera por elas), as transferências da
 * recuperação a avisar e o último batimento. As reservas do limite por hora ficam na {@link ReservasDaHora}.
 */
@Component
@NoPerfilAtendimento
public class EstadoDoAgendador {

	private final ReservasDaHora reservas;
	private final Set<Long> emProcesso = new HashSet<>();
	private final Set<Thread> tarefas = new HashSet<>();
	private final Set<Thread> enviando = new HashSet<>();
	/** Os avisos da subida de cada cliente (a recuperação e o aviso rodam no contexto dele): {@code cliente -> conversas}. */
	private final java.util.Map<Long, List<Long>> avisosDaSubida = new java.util.HashMap<>();
	private String ultimoBatimento;

	EstadoDoAgendador(ReservasDaHora reservas) {
		this.reservas = reservas;
	}

	/** Zera tudo (o monkeypatch dos testes do Python). */
	public synchronized void zerar() {
		emProcesso.clear();
		tarefas.clear();
		enviando.clear();
		avisosDaSubida.clear();
		ultimoBatimento = null;
		reservas.zerar();
	}

	/** len(_em_processo): as vagas ocupadas. */
	public synchronized int ocupadas() {
		return emProcesso.size();
	}

	public synchronized boolean emProcesso(long conversaId) {
		return emProcesso.contains(conversaId);
	}

	public synchronized String ultimoBatimento() {
		return ultimoBatimento;
	}

	public int reservadas(long numeroId) {
		return reservas.reservadas(numeroId);
	}

	// --- uso do Agendador ---

	synchronized boolean ocupar(long conversaId) {
		return emProcesso.add(conversaId);
	}

	synchronized void registrarTarefa(Thread tarefa) {
		tarefas.add(tarefa);
	}

	synchronized void terminou(Thread tarefa, long conversaId) {
		tarefas.remove(tarefa);
		enviando.remove(tarefa);
		emProcesso.remove(conversaId);
	}

	synchronized List<Thread> tarefas() {
		return new ArrayList<>(tarefas);
	}

	synchronized boolean enviando(Thread tarefa) {
		return enviando.contains(tarefa);
	}

	synchronized void comecouEnviar(Thread tarefa) {
		enviando.add(tarefa);
	}

	synchronized void parouDeEnviar(Thread tarefa) {
		enviando.remove(tarefa);
	}

	synchronized void ultimoBatimento(String momento) {
		ultimoBatimento = momento;
	}

	private static long clienteAtual() {
		return br.com.confirmia.assistente.base.cliente.ContextoDoCliente.atual().map(c -> c.valor()).orElse(0L);
	}

	synchronized void avisosDaSubida(List<Long> conversas) {
		avisosDaSubida.put(clienteAtual(), new ArrayList<>(conversas));
	}

	synchronized List<Long> tirarAvisosDaSubida() {
		List<Long> copia = avisosDaSubida.remove(clienteAtual());
		return copia == null ? new ArrayList<>() : copia;
	}

	synchronized void aviso(long conversaId) {
		avisosDaSubida.computeIfAbsent(clienteAtual(), k -> new ArrayList<>()).add(conversaId);
	}
}
