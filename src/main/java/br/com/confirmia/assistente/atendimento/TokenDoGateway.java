package br.com.confirmia.assistente.atendimento;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.JsonDoPythonLido;
import br.com.confirmia.assistente.nucleo.Monotonico;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/**
 * O token do gateway em memória (D10, gateway.py:305-425, seção 2 do contrato): o token em cache, o bloqueio de 10 s depois de um login com
 * erro e os 8 últimos Bearer recebidos. Nunca vai ao banco nem ao log. Um login por vez ({@link ReentrantLock}, com reconferência dentro
 * dele). O tempo do token é o {@link Monotonico}; o {@code valido_ate} do painel vem do {@link Clock}.
 */
@Component("tokenDaIntegracao")
@NoPerfilAtendimento
public class TokenDoGateway {

	private static final Logger log = LoggerFactory.getLogger(TokenDoGateway.class);
	static final int BLOQUEIO_LOGIN_S = 10;
	static final int VALIDADE_MAX_S = 86400;
	static final int RENOVAR_ANTES_S = 60;
	static final double RENOVAR_FRACAO = 0.2;
	private static final Pattern FORMA_DO_TOKEN = Pattern.compile("[\\x21-\\x7e]{1,4096}");
	private static final int RECENTES = 8;

	private record Token(String valor, long renovarEm, long expiraEm, String validoAte) {
	}

	private record Bloqueio(long ate, String codigo) {
	}

	private final ConfigDaEmpresa config;
	private final HttpDaEmpresa http;
	private final PrazosDaEmpresa prazos;
	private final Monotonico monotonico;
	private final Clock relogio;
	private final ReentrantLock trava = new ReentrantLock();
	private volatile Token token;
	private volatile Bloqueio bloqueio;
	private final ArrayDeque<String> recentes = new ArrayDeque<>();

	TokenDoGateway(ConfigDaEmpresa config, HttpDaEmpresa http, PrazosDaEmpresa prazos, Monotonico monotonico, Clock relogio) {
		this.config = config;
		this.http = http;
		this.prazos = prazos;
		this.monotonico = monotonico;
		this.relogio = relogio;
	}

	/** Só o horário até quando o token em cache vale, para o painel (13b); nunca o token. */
	public String tokenValidoAte() {
		Token atual = token;
		return atual == null ? null : atual.validoAte();
	}

	/** Depois de um 401: só se o token recusado ainda for o atual (outro pedido pode já ter renovado). */
	public synchronized void invalidar(String valor) {
		Token atual = token;
		if (atual != null && atual.valor().equals(valor)) {
			token = null;
		}
	}

	/** O token atual e os recentes: segredos (um pedido em espera pode ter usado um já renovado, e o gateway pode ecoá-lo). */
	List<String> segredos() {
		var lista = new ArrayList<String>();
		Token atual = token;
		if (atual != null) {
			lista.add(atual.valor());
		}
		synchronized (recentes) {
			lista.addAll(recentes);
		}
		return lista;
	}

	/** Gancho de teste: esquece o token, o bloqueio e os recentes. */
	public synchronized void zerar() {
		token = null;
		bloqueio = null;
		synchronized (recentes) {
			recentes.clear();
		}
	}

	public String obterToken() {
		return obterToken(new HttpDaEmpresa.Cancelavel());
	}

	/**
	 * O token em cache ou um login (um por vez, com reconferência dentro da trava). Login com erro bloqueia novos logins por
	 * {@value #BLOQUEIO_LOGIN_S} s: nesse intervalo, falha na hora com o mesmo código (ou usa o token antigo, se ele ainda não venceu).
	 */
	String obterToken(HttpDaEmpresa.Cancelavel cancelavel) {
		Token atual = token;
		if (atual != null && monotonico.nanos() < atual.renovarEm()) {
			return atual.valor();
		}
		try {
			trava.lockInterruptibly();
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
			throw new CancellationException("login interrompido");
		}
		try {
			atual = token;
			long agora = monotonico.nanos();
			if (atual != null && agora < atual.renovarEm()) {
				return atual.valor();
			}
			boolean aindaVale = atual != null && agora < atual.expiraEm();
			Bloqueio bloqueado = bloqueio;
			if (bloqueado != null && agora < bloqueado.ate()) {
				if (aindaVale) {
					return atual.valor();
				}
				throw new ClienteDoGateway.Falha(bloqueado.codigo(), null);
			}
			Token novo;
			try {
				novo = login(cancelavel);
			}
			catch (ClienteDoGateway.Falha falha) {
				bloqueio = new Bloqueio(monotonico.nanos() + Duration.ofSeconds(BLOQUEIO_LOGIN_S).toNanos(), falha.codigo());
				log.warn("Gateway da empresa ({}): login recusado ou sem resposta ({}): novos logins só daqui a {} s",
						LeituraDaConfigDaEmpresa.host(config.gatewayUrl()), falha.codigo(), BLOQUEIO_LOGIN_S);
				if (aindaVale) {
					return atual.valor();
				}
				throw falha;
			}
			bloqueio = null;
			token = novo;
			return novo.valor();
		}
		finally {
			trava.unlock();
		}
	}

	/**
	 * O login do teste de integração do painel (13b, gateway.py:1005-1028): próprio, nunca usa nem troca o token em cache nem arma o
	 * bloqueio de 10 s. O Bearer novo entra nos recentes (a máscara o conhece).
	 */
	String loginProprio(HttpDaEmpresa.Cancelavel cancelavel) {
		return login(cancelavel).valor();
	}

	/** Um login novo no {@code /auth}. {@link ClienteDoGateway.Falha} com o código auth_* em qualquer erro. */
	private Token login(HttpDaEmpresa.Cancelavel cancelavel) {
		HttpDaEmpresa.Resposta resposta;
		try {
			resposta = http.postarComPrazo(config.gatewayUrl() + "/auth", new byte[0],
					Map.of("x-client-id", config.clientId(), "x-client-secret", config.clientSecret()), prazos.conexao(), prazos.leituraGateway(),
					prazos.auth(), cancelavel);
		}
		catch (HttpDaEmpresa.CorpoGrande grande) {
			throw new ClienteDoGateway.Falha("auth_fora_do_contrato", 200);
		}
		catch (IOException falhaDeRede) {
			var tipo = HttpDaEmpresa.classificar(falhaDeRede);
			// ConnectTimeout é um TimeoutException do httpx: aqui vira auth_timeout (no /integracao, conexao)
			boolean timeout = tipo == HttpDaEmpresa.Falha.TIMEOUT || tipo == HttpDaEmpresa.Falha.CONNECT_TIMEOUT;
			throw new ClienteDoGateway.Falha(timeout ? "auth_timeout" : "auth_conexao", null);
		}
		int status = resposta.status();
		if (status >= 400 && status <= 499) {
			throw new ClienteDoGateway.Falha("auth_4xx", status);
		}
		if (status >= 500 && status <= 599) {
			throw new ClienteDoGateway.Falha("auth_5xx", status);
		}
		if (status != 200) {
			throw new ClienteDoGateway.Falha("auth_fora_do_contrato", status);
		}
		Object dados;
		try {
			dados = JsonDoPythonLido.lerBytes(resposta.corpo());
		}
		catch (RuntimeException | StackOverflowError invalido) {
			dados = null;
		}
		Object valor = dados instanceof Map<?, ?> m ? m.get("token") : null;
		Object validade = dados instanceof Map<?, ?> m ? m.get("segundosParaExpiracao") : null;
		if (!(valor instanceof String texto) || !FORMA_DO_TOKEN.matcher(texto).matches() || !(validade instanceof java.math.BigInteger segundos)
				|| segundos.signum() < 1 || segundos.compareTo(java.math.BigInteger.valueOf(VALIDADE_MAX_S)) > 0) {
			throw new ClienteDoGateway.Falha("auth_fora_do_contrato", 200);
		}
		int validadeS = segundos.intValue();
		synchronized (recentes) {
			recentes.addLast(texto);
			while (recentes.size() > RECENTES) {
				recentes.removeFirst();
			}
		}
		long agora = monotonico.nanos();
		double antesS = validadeS - Math.min(RENOVAR_ANTES_S, validadeS * RENOVAR_FRACAO);
		String validoAte = Tempo.formatar(LocalDateTime.parse(Tempo.agora(relogio)).plusSeconds(validadeS));
		return new Token(texto, agora + Math.round(antesS * 1e9), agora + validadeS * 1_000_000_000L, validoAte);
	}
}
