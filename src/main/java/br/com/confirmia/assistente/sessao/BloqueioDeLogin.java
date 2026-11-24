package br.com.confirmia.assistente.sessao;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;

/**
 * A força bruta no login e na troca de senha (rotas.py:211-256), em memória: 5 falhas por IP ou por login em 60 s, e 20
 * somando todos os IPs (as falhas por login não entram nessa soma: já estão no IP). Bloqueado, 429 com Retry-After.
 * O tempo vem do {@link Clock} injetado (o teste o controla). Tudo sob um lock só, então falhas simultâneas nunca deixam
 * passar mais tentativas que o limite.
 */
@Component
public class BloqueioDeLogin {

	public static final int LIMITE_POR_IP_OU_LOGIN = 5;
	public static final int LIMITE_GLOBAL = 20;
	public static final long JANELA_SEGUNDOS = 60;
	/** Sem IP: nenhum IP tem este prefixo, então a chave do login nunca colide com a de um IP. */
	private static final String PREFIXO_LOGIN = "login:";

	private final Clock relogio;
	/** IP (ou "login:<login>") -> momentos das falhas, em segundos, no último minuto. */
	private final Map<String, List<Double>> falhas = new HashMap<>();

	BloqueioDeLogin(Clock relogio) {
		this.relogio = relogio;
	}

	private double agora() {
		var instante = relogio.instant();
		return instante.getEpochSecond() + instante.getNano() / 1e9;
	}

	/** 429 se o IP (ou o login, se vier) está bloqueado. */
	public synchronized void recusarSeBloqueado(String ip, String login) {
		limparAntigas();
		var doIp = falhas.getOrDefault(ip, List.of());
		var doLogin = login == null ? List.<Double>of() : falhas.getOrDefault(PREFIXO_LOGIN + login, List.of());
		List<Double> bloqueio = null;
		if (doIp.size() >= LIMITE_POR_IP_OU_LOGIN) {
			bloqueio = doIp;
		}
		else if (doLogin.size() >= LIMITE_POR_IP_OU_LOGIN) {
			bloqueio = doLogin;
		}
		else {
			var todas = new ArrayList<Double>();
			falhas.forEach((chave, lista) -> {
				if (!chave.startsWith(PREFIXO_LOGIN)) {
					todas.addAll(lista);
				}
			});
			if (todas.size() >= LIMITE_GLOBAL) {
				bloqueio = todas;
			}
		}
		if (bloqueio != null) {
			long espera = Math.max(1, (long) (java.util.Collections.min(bloqueio) + JANELA_SEGUNDOS - agora()) + 1);
			throw new ErroHttp(429, "Muitas tentativas erradas: espere um minuto", Map.of("Retry-After", String.valueOf(espera)));
		}
	}

	public synchronized void contarFalha(String ip, String login) {
		double agora = agora();
		falhas.computeIfAbsent(ip, chave -> new ArrayList<>()).add(agora);
		if (login != null) {
			falhas.computeIfAbsent(PREFIXO_LOGIN + login, chave -> new ArrayList<>()).add(agora);
		}
	}

	/**
	 * A conferência e a contagem na mesma seção crítica (o Python não tem await entre uma e outra): recusa se bloqueado
	 * e, se {@code falhou} der verdadeiro, conta a falha. Devolve o que o {@code falhou} disse.
	 */
	public synchronized boolean conferirEContar(String ip, String login, BooleanSupplier falhou) {
		recusarSeBloqueado(ip, login);
		boolean falha = falhou.getAsBoolean();
		if (falha) {
			contarFalha(ip, login);
		}
		return falha;
	}

	private void limparAntigas() {
		double limite = agora() - JANELA_SEGUNDOS;
		// Todos os IPs: o mapa não cresce com quem tentou uma vez e sumiu
		falhas.values().forEach(lista -> lista.removeIf(t -> t <= limite));
		falhas.values().removeIf(List::isEmpty);
	}
}
