package br.com.confirmia.assistente.canal;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.Set;

import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import jakarta.annotation.PreDestroy;

/**
 * Única forma de obter um canal ({@link #doNumero}). Guarda a URL e a chave da Evolution e os clientes HTTP, um por prazo (envio
 * 15 s, mídia 30 s, presença 13 s, fetchInstances 10 s, configuráveis em {@link CanalProperties}).
 *
 * <p>
 * Trava absoluta (spec 08, D16): no profile {@code test}, a URL da Evolution só pode ser o loopback; senão a subida falha
 * (nunca o envio), para nenhum teste falar com a Evolution de verdade.
 */
@Component
@EnableConfigurationProperties(CanalProperties.class)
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
	final PedidosDaEvolution pedidos;
	final CloseableHttpClient httpEnvio;
	final CloseableHttpClient httpMidia;
	final CloseableHttpClient httpPresenca;
	final CloseableHttpClient httpInstancias;

	@Autowired
	Canais(CanalProperties propriedades, Perfil perfil, JdbcClient jdbc, Clock relogio, Monotonico monotonico,
			EnviosEmDuvida emDuvida, LocksDeConversa locks, Environment ambiente) {
		String urlConfigurada = propriedades.evolutionUrl();
		if (ambiente.acceptsProfiles(Profiles.of("test")) && !loopback(urlConfigurada)) {
			throw new IllegalStateException("assistente.evolution-url fora do loopback no profile test: nenhum teste fala com "
					+ "a Evolution de verdade (use http://127.0.0.1:<porta>)");
		}
		this.url = urlConfigurada.replaceAll("/+$", "");
		this.chave = propriedades.evolutionKey();
		this.perfil = perfil;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.monotonico = monotonico;
		this.emDuvida = emDuvida;
		this.locks = locks;
		this.pedidos = new PedidosDaEvolution(chave);
		var prazos = propriedades.canal().prazos();
		this.httpEnvio = ClienteHttp.criar(prazos.envio(), MAX_CONEXOES);
		this.httpMidia = ClienteHttp.criar(prazos.midia(), MAX_CONEXOES);
		this.httpPresenca = ClienteHttp.criar(prazos.presenca(), MAX_CONEXOES);
		this.httpInstancias = ClienteHttp.criar(prazos.instancias(), MAX_CONEXOES);
	}

	/** Com os prazos de sempre: para quem monta os canais fora do contexto do Spring. */
	Canais(String url, String chave, Perfil perfil, JdbcClient jdbc, Clock relogio, Monotonico monotonico,
			EnviosEmDuvida emDuvida, LocksDeConversa locks, Environment ambiente) {
		this(CanalProperties.padrao(url, chave), perfil, jdbc, relogio, monotonico, emDuvida, locks, ambiente);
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

	/** Aborta o pedido que a thread tem em curso, se houver (a thread já deve ter sido interrompida: o canal então a trata como cancelada). */
	public void abortarPedidoDe(Thread thread) {
		pedidos.abortarPedidoDe(thread);
	}

	public CanalDoNumero doNumero(NumeroDoCanal numero) {
		return new CanalEvolution(this, numero);
	}

	@PreDestroy
	void fechar() throws IOException {
		httpEnvio.close();
		httpMidia.close();
		httpPresenca.close();
		httpInstancias.close();
	}
}
