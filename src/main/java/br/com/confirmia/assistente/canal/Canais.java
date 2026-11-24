package br.com.confirmia.assistente.canal;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import br.com.confirmia.assistente.base.whatsapp.CanalDoNumero;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;
import jakarta.annotation.PreDestroy;

/**
 * Única forma de obter um canal ({@code canal_do_numero}, canal.py:379-381). Guarda a URL e a chave da Evolution e os
 * clientes HTTP (um por timeout: envio 15 s, mídia 30 s, presença 13 s, fetchInstances 10 s).
 *
 * <p>
 * Trava absoluta (spec 08, D16): no profile {@code test}, a URL da Evolution só pode ser o loopback; senão a subida falha
 * (nunca o envio), para nenhum teste falar com a Evolution de verdade.
 */
@Component
public class Canais {

	private static final int MAX_CONEXOES = 100;

	final String url;
	final String chave;
	final Perfil perfil;
	final JdbcClient jdbc;
	final Clock relogio;
	final Monotonico monotonico;
	final EnviosEmDuvida emDuvida;
	final LocksDeConversa locks;
	final CloseableHttpClient httpEnvio = ClienteHttp.criar(Duration.ofSeconds(15), MAX_CONEXOES);
	final CloseableHttpClient httpMidia = ClienteHttp.criar(Duration.ofSeconds(30), MAX_CONEXOES);
	final CloseableHttpClient httpPresenca = ClienteHttp.criar(Duration.ofSeconds(13), MAX_CONEXOES);
	final CloseableHttpClient httpInstancias = ClienteHttp.criar(Duration.ofSeconds(10), MAX_CONEXOES);

	Canais(@Value("${assistente.evolution-url:}") String url, @Value("${assistente.evolution-key:}") String chave,
			Perfil perfil, JdbcClient jdbc, Clock relogio, Monotonico monotonico, EnviosEmDuvida emDuvida,
			LocksDeConversa locks, Environment ambiente) {
		if (ambiente.acceptsProfiles(Profiles.of("test")) && !loopback(url)) {
			throw new IllegalStateException("assistente.evolution-url fora do loopback no profile test: nenhum teste fala com "
					+ "a Evolution de verdade (use http://127.0.0.1:<porta>)");
		}
		this.url = url.replaceAll("/+$", "");
		this.chave = chave;
		this.perfil = perfil;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.monotonico = monotonico;
		this.emDuvida = emDuvida;
		this.locks = locks;
	}

	static boolean loopback(String url) {
		try {
			String host = URI.create(url).getHost();
			return host != null && Set.of("127.0.0.1", "localhost").contains(host);
		}
		catch (IllegalArgumentException invalida) {
			return false;
		}
	}

	/** O pedido HTTP de envio ou verificação em curso de cada thread: o desligamento do envio em massa o aborta (spec 16, D8). */
	final java.util.Map<Thread, java.util.concurrent.atomic.AtomicReference<org.apache.hc.client5.http.classic.methods.HttpPost>> emCurso = new java.util.concurrent.ConcurrentHashMap<>();

	/** Aborta o pedido que a thread tem em curso, se houver (a thread já deve ter sido interrompida: o canal então a trata como cancelada). */
	public void abortarPedidoDe(Thread thread) {
		var atual = emCurso.get(thread);
		var pedido = atual == null ? null : atual.get();
		if (pedido != null) {
			pedido.abort();
		}
	}

	public CanalDoNumero doNumero(NumeroDoCanal numero) {
		return new CanalEvolution(this, numero);
	}

	@PreDestroy
	void fechar() throws java.io.IOException {
		httpEnvio.close();
		httpMidia.close();
		httpPresenca.close();
		httpInstancias.close();
	}
}
