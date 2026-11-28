package br.com.confirmia.assistente.base.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.apache.catalina.valves.RemoteIpValve;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.PropriedadesDoMain;
import br.com.confirmia.assistente.sessao.BaseDeSessao;

/**
 * Spec 18b, D8 (CA18.11): o IP real atras do Caddy. Servidor Tomcat de verdade numa porta aleatoria (o MockMvc nao passa pelo
 * {@code RemoteIpValve}), com o {@code server.forward-headers-strategy} lido do {@code application.properties} da producao: se a chave
 * nao estiver la, o contexto sobe com {@code none} e os testes falham. Pedidos reais saem de 127.0.0.1 com {@code X-Forwarded-For}.
 *
 * <p>
 * O caso do {@code RemoteAddr} publico (93.184.216.34) nao da para fazer sair de um socket real: confere-se o regex dos proxies
 * internos do valve do Tomcat (o dele, o do contexto), que e o que decide em quem se confia.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IpRealTest extends BaseDeSessao {

	@DynamicPropertySource
	static void estrategiaDaProducao(DynamicPropertyRegistry registro) {
		String valor = PropriedadesDoMain.ler("server.forward-headers-strategy");
		registro.add("server.forward-headers-strategy", () -> valor == null ? "none" : valor);
	}

	@Autowired
	private Environment ambiente2;
	@Autowired
	private ServletWebServerApplicationContext contexto;

	private final HttpClient http = HttpClient.newHttpClient();

	private int login(String senha, String xff) throws Exception {
		var pedido = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + ambiente2.getProperty("local.server.port") + "/api/auth/login"))
				.header("Content-Type", "application/json")
				// as tentativas erradas vão sem usuário (contam só no IP e no global); a certa é a do dono, com usuário, e não herda o bloqueio por login
				.POST(HttpRequest.BodyPublishers
						.ofString(senha.equals(adminPassword) ? "{\"usuario\":\"dono\",\"senha\":\"" + senha + "\"}" : "{\"senha\":\"" + senha + "\"}"));
		if (xff != null) {
			pedido.header("X-Forwarded-For", xff);
		}
		return http.send(pedido.build(), HttpResponse.BodyHandlers.ofString()).statusCode();
	}

	@Test
	void ca18_11_a_producao_configura_forward_headers_strategy_native() {
		assertThat(PropriedadesDoMain.ler("server.forward-headers-strategy")).isEqualTo("native");
	}

	@Test
	void ca18_11_cinco_senhas_erradas_bloqueiam_o_ip_do_x_forwarded_for_e_nao_o_do_caddy() throws Exception {
		for (int i = 0; i < LIMITE; i++) {
			assertThat(login("errada", "198.51.100.7")).isEqualTo(401);
		}
		assertThat(login("errada", "198.51.100.7")).as("o IP 198.51.100.7 esta bloqueado").isEqualTo(429);
		assertThat(login(adminPassword, "198.51.100.7")).as("nem a senha certa entra").isEqualTo(429);
	}

	@Test
	void ca18_11_outro_ip_no_x_forwarded_for_continua_logando() throws Exception {
		for (int i = 0; i < LIMITE; i++) {
			login("errada", "198.51.100.7");
		}
		assertThat(login(adminPassword, "198.51.100.8")).isEqualTo(200);
	}

	@Test
	void ca18_11_sem_x_forwarded_for_conta_o_ip_do_proprio_socket() throws Exception {
		for (int i = 0; i < LIMITE; i++) {
			assertThat(login("errada", null)).isEqualTo(401);
		}
		assertThat(login("errada", null)).isEqualTo(429);
		assertThat(login(adminPassword, "198.51.100.9")).as("outro IP via proxy nao herda o bloqueio do 127.0.0.1").isEqualTo(200);
	}

	@Test
	void ca18_11_x_forwarded_for_em_cadeia_vale_o_ultimo_salto_nao_confiavel() throws Exception {
		// cliente forja "1.2.3.4", o Caddy acrescenta o IP real "198.51.100.20": vale o IP real, nao o forjado
		for (int i = 0; i < LIMITE; i++) {
			login("errada", "1.2.3.4, 198.51.100.20");
		}
		assertThat(login("errada", "1.2.3.4, 198.51.100.20")).isEqualTo(429);
		assertThat(login(adminPassword, "198.51.100.21")).isEqualTo(200);
	}

	@Test
	void ca18_11_so_redes_privadas_e_loopback_sao_proxies_de_confianca_um_remoteaddr_publico_nao() {
		var tomcat = ((TomcatWebServer) contexto.getWebServer()).getTomcat();
		RemoteIpValve valve = null;
		for (var v : tomcat.getEngine().getPipeline().getValves()) {
			if (v instanceof RemoteIpValve r) {
				valve = r;
			}
		}
		assertThat(valve).as("o RemoteIpValve do native").isNotNull();
		assertThat(valve.getRemoteIpHeader()).isEqualToIgnoringCase("X-Forwarded-For");
		// No Boot 4.1 o internalProxies e uma lista de CIDR separada por virgula ("10.0.0.0/8, 127.0.0.0/8, ..."), e nao uma regex
		String lista = valve.getInternalProxies();
		assertThat(lista).as("internalProxies").isNotBlank();
		for (String interno : new String[]{"127.0.0.1", "10.1.2.3", "172.18.0.2", "192.168.1.5", "0:0:0:0:0:0:0:1"}) {
			assertThat(confia(lista, interno)).as(interno + " em " + lista).isTrue();
		}
		for (String publico : new String[]{"93.184.216.34", "198.51.100.7", "8.8.8.8", "172.32.0.1"}) {
			assertThat(confia(lista, publico)).as(publico + " em " + lista).isFalse();
		}
	}

	private static boolean confia(String lista, String ip) {
		try {
			byte[] alvo = java.net.InetAddress.getByName(ip).getAddress();
			for (String entrada : lista.split("[,|]")) {
				String e = entrada.trim();
				if (e.isEmpty()) {
					continue;
				}
				int barra = e.indexOf('/');
				byte[] rede = java.net.InetAddress.getByName(barra < 0 ? e : e.substring(0, barra)).getAddress();
				int bits = barra < 0 ? rede.length * 8 : Integer.parseInt(e.substring(barra + 1));
				if (rede.length != alvo.length) {
					continue;
				}
				boolean igual = true;
				for (int i = 0; i < bits && igual; i++) {
					igual = ((rede[i / 8] ^ alvo[i / 8]) & (0x80 >> (i % 8))) == 0;
				}
				if (igual) {
					return true;
				}
			}
			return false;
		}
		catch (java.net.UnknownHostException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
