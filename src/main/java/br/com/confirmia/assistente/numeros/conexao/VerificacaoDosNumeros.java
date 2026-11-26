package br.com.confirmia.assistente.numeros.conexao;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.numeros.NumerosProperties;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import jakarta.annotation.PreDestroy;

/**
 * A verificação periódica dos números e o alerta no healthchecks (numeros.py:622-818): consulta o estado de cada número
 * ativo do perfil, atualiza o status, tenta a reconexão automática (D3 da 35), confere o pareamento duplicado (D5) e
 * pinga o HC_NUMEROS_URL. A URL do check é o próprio segredo de quem pinga: nunca vai para log, nem no erro.
 */
@Component
@EnableConfigurationProperties(NumerosProperties.class)
public class VerificacaoDosNumeros {

	private static final Logger log = LoggerFactory.getLogger("assistente");

	/** Quem espera entre os ciclos do laço; nos testes, um que anota a espera e não dorme. */
	public interface Esperador {
		void esperar(Duration duracao) throws InterruptedException;
	}

	private static final Duration VERIFICAR_A_CADA = Duration.ofMinutes(5);
	private static final Duration TOLERANCIA_FORA_DO_AR = Duration.ofMinutes(5);
	/** Evolution sem responder: o alerta só sai se persistir esse tanto de ciclos seguidos. */
	private static final int CICLOS_SEM_RESPOSTA_PARA_ALERTA = 3;
	private static final Duration TIMEOUT_PING = Duration.ofSeconds(10);
	/** D3: espera entre tentativas de reconexão automática, em segundos (1, 2, 5, 10 e depois 30 min). */
	private static final long[] ESPERAS_RECONEXAO = {60, 120, 300, 600, 1800};
	/** 35c D2: reconexões automáticas seguidas, respondidas e sem open, que valem sessão perdida. */
	private static final int LIMITE_RECONEXOES_RESPONDIDAS = 6;
	private static final long SEGUNDO = 1_000_000_000L;
	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

	private final RepositorioDeNumeros repositorio;
	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;
	private final MaquinaDeConexao maquina;
	private final Monotonico relogio;
	private final Clock calendario;
	private final String hcUrl;
	private final PercursoDosClientes percurso;
	private final CloseableHttpClient http = ClienteHttp.criar(TIMEOUT_PING);

	VerificacaoDosNumeros(RepositorioDeNumeros repositorio, ClienteEvolution evolution, EstadoDasConexoes estado,
			MaquinaDeConexao maquina, Monotonico relogio, Clock calendario,
			NumerosProperties propriedades, PercursoDosClientes percurso) {
		this.repositorio = repositorio;
		this.evolution = evolution;
		this.estado = estado;
		this.maquina = maquina;
		this.relogio = relogio;
		this.calendario = calendario;
		this.hcUrl = propriedades.urlDoHealthchecks();
		this.percurso = percurso;
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		http.close();
	}

	/**
	 * Laço da tarefa de fundo. Espera o primeiro intervalo antes de verificar: na subida o status vem do
	 * connection.update, e a Evolution pode ainda estar subindo junto. Atraso fixo entre os ciclos; uma exceção no
	 * ciclo só vai para o log.
	 */
	public void laco(Esperador esperador) throws InterruptedException {
		while (true) {
			esperador.esperar(VERIFICAR_A_CADA);
			try {
				verificarNumeros();
			}
			catch (java.util.concurrent.CancellationException parando) {
				throw new InterruptedException("verificação dos números cancelada");
			}
			catch (Exception e) {
				log.error("Falha na verificação periódica dos números", e);
			}
		}
	}

	/** O resultado da verificação de um cliente: os números com problema e se todos estão conectados. */
	private record Verificado(List<String> problemas, boolean todosConectados, List<Numero> conectados, Set<Long> idsAtivos) {
	}

	/**
	 * Uma volta (F3, D8): percorre os clientes ativos e pinga o healthchecks <b>uma vez</b>, com o resultado somado de todos: sucesso só se todos os
	 * números de todos os clientes estão conectados; {@code /fail} se algum está fora há mais de 5 min; um cliente cuja verificação falhou conta como
	 * falha. Devolve a descrição dos números com problema (apelido e horário, nunca o telefone nem o nome do cliente).
	 */
	public List<String> verificarNumeros() {
		var problemas = new ArrayList<String>();
		var todosConectados = new boolean[]{true};
		var conectados = new ArrayList<Numero>();
		Set<Long> idsAtivos = new HashSet<>();
		var resultado = percurso.paraCada(Alcance.ATIVOS, "verificação dos números", cliente -> {
			Verificado verificado = verificarDoCliente();
			problemas.addAll(verificado.problemas());
			todosConectados[0] &= verificado.todosConectados();
			conectados.addAll(verificado.conectados());
			idsAtivos.addAll(verificado.idsAtivos());
		});
		if (resultado.falhas() > 0) {
			todosConectados[0] = false;
			problemas.add("verificação de um cliente falhou");
		}
		else {
			// O que é do estado em memória (global, por id de número e por instância da Evolution) é conferido uma vez por volta, com os números de todos
			// os clientes: por cliente, a volta de um apagaria os ciclos e os avisos do outro. Com um cliente que falhou, fica como estava
			estado.zerarCiclosFora(idsAtivos);
			verificarPareamentoDuplicado(conectados);
		}
		if (!problemas.isEmpty()) {
			String lista = String.join(", ", problemas);
			log.warn("Números fora do ar: {}", lista);
			pingar("/fail", "Desconectados: " + lista);
		}
		else if (todosConectados[0]) {
			pingar("", null);
		}
		return problemas;
	}

	/** Um cliente (no contexto dele): consulta o estado de cada número ativo e atualiza o status. Não pinga: quem pinga é a volta. */
	private Verificado verificarDoCliente() {
		List<Numero> ativos = repositorio.listar().stream().filter(Numero::ativo).toList();
		LocalDateTime agora = LocalDateTime.now(calendario);
		List<String> problemas = new ArrayList<>();
		boolean todosConectados = true;
		List<Numero> conectados = new ArrayList<>();
		// Número do outro perfil não é consultado nem entra no alerta
		List<Numero> numeros = ativos.stream().filter(n -> maquina.doPerfil(n.instancia(), "verificar o estado")).toList();
		for (Numero numero : numeros) {
			long id = numero.id();
			String estadoDaEvolution;
			try {
				estadoDaEvolution = evolution.estado(numero.instancia());
			}
			catch (Exception e) {
				int ciclos = estado.contarCicloSemResposta(id);
				log.error("Verificação: estado da instância {} indisponível ({}, {} ciclo(s) seguido(s))",
						numero.instancia(), e.getClass().getSimpleName(), ciclos);
				todosConectados = false;
				if (ciclos >= CICLOS_SEM_RESPOSTA_PARA_ALERTA) {
					problemas.add(numero.apelido() + " (Evolution sem resposta)");
				}
				continue;
			}
			estado.zerarCicloSemResposta(id);
			String status = StatusDaConexao.daEvolution(estadoDaEvolution).map(StatusDaConexao::valor).orElse(null);
			if ("open".equals(estadoDaEvolution)) {
				estado.limparReconexao(id);
			}
			Numero atual;
			try {
				if (status != null) {
					repositorio.atualizarStatus(id, status, null, null);
					if (status.equals("conectado")) {
						estado.removerPareamento(id);
					}
				}
				atual = repositorio.achar(id).orElse(numero);
			}
			catch (Exception e) {
				log.error("Verificação: falha ao atualizar o status da instância {}", numero.instancia(), e);
				atual = numero;
			}
			if ("open".equals(estadoDaEvolution)) {
				conectados.add(atual);
			}
			else if ("close".equals(estadoDaEvolution)) {
				reconectarSozinho(numero);
			}
			if (estado.conflitoAtivo(numero.instancia())) {
				todosConectados = false;
				problemas.add(atual.apelido() + " (conflito de sessão)");
				continue;
			}
			if ("conectado".equals(atual.status())) {
				continue;
			}
			todosConectados = false;
			LocalDateTime desde = momento(atual.statusEm());
			if (desde == null) {
				problemas.add(atual.apelido() + " (desde horário desconhecido)");
			}
			else if (Duration.between(desde, agora).compareTo(TOLERANCIA_FORA_DO_AR) > 0) {
				problemas.add(atual.apelido() + " (desde " + desde.format(HORA) + ")");
			}
		}
		// Número desativado ou excluído não acumula ciclos para quando voltar (conferido pela volta, com os ids de todos os clientes)
		Set<Long> idsAtivos = new HashSet<>();
		numeros.forEach(n -> idsAtivos.add(n.id()));
		return new Verificado(problemas, todosConectados, conectados, idsAtivos);
	}

	private static LocalDateTime momento(String texto) {
		if (texto == null) {
			return null;
		}
		try {
			return LocalDateTime.parse(texto);
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}

	/**
	 * D3: instância fechada por queda (motivo diferente de 401) volta com um connect, com espera crescente entre as
	 * tentativas. Logout, conflito e pareamento em andamento não são tentados; nunca levanta exceção. Tudo roda sob o lock
	 * da instância: a conferência de sessão encerrada depois do connect é atômica, como no Python (sem await ali).
	 */
	void reconectarSozinho(Numero numero) {
		String instancia = numero.instancia();
		long id = numero.id();
		var lock = estado.lockDe(instancia);
		lock.lock();
		try {
			if (estado.sessaoEncerrada(instancia) || estado.conflitoAtivo(instancia)) {
				return;
			}
			long agora = relogio.nanos();
			var inicio = estado.pareamentoDe(id);
			if (inicio.isPresent() && agora - inicio.getAsLong() <= EstadoDasConexoes.PRAZO_PAREAMENTO) {
				return;
			}
			var anterior = estado.reconexaoDe(id);
			if (anterior != null && agora < anterior.devido()) {
				return;
			}
			var marca = estado.ultimoConnect(instancia);
			String resultado = null; // fica null se o connect falhou (35c D2: não conta nem zera)
			try {
				resultado = maquina.iniciarConexao(numero, "automática", "close", null).estado();
			}
			catch (Exception e) {
				log.error("Reconexão automática da instância {} falhou: {}", instancia, e.getClass().getSimpleName());
			}
			if (estado.ultimoConnect(instancia).equals(marca)) {
				return; // as regras da D1 seguraram: tenta de novo no próximo ciclo
			}
			if (estado.sessaoEncerrada(instancia)) {
				return; // 35c D1: o connect pediu QR
			}
			int respondidas = anterior == null ? 0 : anterior.respondidas();
			if ("open".equals(resultado)) {
				respondidas = 0;
			}
			else if (resultado != null) {
				respondidas++;
			}
			if (respondidas >= LIMITE_RECONEXOES_RESPONDIDAS) {
				maquina.marcarSessaoPerdida(numero, respondidas + " reconexões automáticas sem conectar");
				return;
			}
			int tentativas = (anterior == null ? 0 : anterior.n()) + 1;
			long espera = ESPERAS_RECONEXAO[Math.min(tentativas, ESPERAS_RECONEXAO.length) - 1];
			String proxima = LocalDateTime.now(calendario).plusSeconds(espera).format(SEGUNDOS);
			estado.guardarReconexao(id, new EstadoDasConexoes.Reconexao(tentativas, agora + espera * SEGUNDO, respondidas, proxima));
			log.info("Instância {}: reconexão automática nº {} ({} de {} respondidas); próxima em {} min se não conectar",
					instancia, tentativas, respondidas, LIMITE_RECONEXOES_RESPONDIDAS, espera / 60);
		}
		finally {
			lock.unlock();
		}
	}

	/** D5: o mesmo ownerJid em outra instância da Evolution. Só o nome da outra instância é guardado. */
	private void verificarPareamentoDuplicado(List<Numero> conectados) {
		if (conectados.isEmpty()) {
			estado.limparAvisos();
			return;
		}
		List<ClienteEvolution.InstanciaDaEvolution> todas;
		try {
			todas = evolution.instancias();
		}
		catch (Exception e) {
			log.warn("Verificação: fetchInstances indisponível ({}): avisos de pareamento duplicado mantidos",
					e.getClass().getSimpleName());
			return;
		}
		Map<String, String> donoDe = new LinkedHashMap<>();
		for (var i : todas) {
			if (i.ownerJid() != null) {
				donoDe.put(i.name(), i.ownerJid());
			}
		}
		Map<String, String> novos = new LinkedHashMap<>();
		for (Numero numero : conectados) {
			String dono = donoDe.get(numero.instancia());
			if (dono == null) {
				continue;
			}
			// sorted() do Python: pela ordem dos pontos de código
			var outras = new ArrayList<String>();
			donoDe.forEach((nome, jid) -> {
				if (jid.equals(dono) && !nome.equals(numero.instancia())) {
					outras.add(nome);
				}
			});
			if (!outras.isEmpty()) {
				outras.sort(VerificacaoDosNumeros::porPontoDeCodigo);
				novos.put(numero.instancia(), "Este celular também está conectado na instância " + String.join(", ", outras));
			}
		}
		estado.trocarAvisos(novos).forEach((instancia, aviso) -> log.warn("Instância {}: {}", instancia, aviso));
	}

	private static int porPontoDeCodigo(String a, String b) {
		int[] x = a.codePoints().toArray();
		int[] y = b.codePoints().toArray();
		return java.util.Arrays.compare(x, y);
	}

	private void pingar(String sufixo, String corpo) {
		if (hcUrl.isEmpty()) {
			return;
		}
		try {
			var alvo = URI.create(hcUrl + sufixo);
			int status;
			if (corpo == null) {
				status = http.execute(new HttpGet(alvo), r -> r.getCode());
			}
			else {
				var pedido = new HttpPost(alvo);
				pedido.setEntity(new ByteArrayEntity(corpo.getBytes(StandardCharsets.UTF_8), null));
				pedido.setHeader("Content-Type", "text/plain; charset=utf-8");
				status = http.execute(pedido, r -> r.getCode());
			}
			if (status < 200 || status >= 300) {
				log.warn("Ping do HC_NUMEROS_URL falhou: o healthchecks respondeu {}", status);
			}
		}
		catch (Exception e) {
			// Só o nome da exceção: a mensagem poderia trazer a URL, que é o segredo do check
			log.warn("Ping do HC_NUMEROS_URL falhou: {}", e.getClass().getSimpleName());
		}
	}
}
