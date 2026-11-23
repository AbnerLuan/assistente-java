package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import javax.net.ssl.SSLContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.nucleo.AmbienteDoProcesso;

/**
 * Base dos testes da spec 13a: a EMPRESA REAL do Java ({@link EmpresaDoAtendimentoReal}, nada de EmpresaDeTeste) contra a
 * {@link EmpresaFalsa} (HTTP) e o {@link GatewayFalso} (HTTPS com certificado sintético), os dois no loopback. As "variáveis de
 * ambiente" vêm de {@code teste.ambiente.*} (cada classe declara as suas, em @DynamicPropertySource, com os métodos estáticos
 * {@link #sincrono} e {@link BaseDoGateway#gateway}); prazos curtos (PrazosDaEmpresa de teste), a espera de 5 s da nova
 * tentativa registrada sem dormir, o cliente TLS confiando só no certificado sintético.
 */
@TestPropertySource(properties = "teste.empresa-real=true")
@Import(BaseDaEmpresa.Duplos13a.class)
public abstract class BaseDaEmpresa extends BaseDoAgendador {

	/** Os prazos curtos de teste (produção: 10 s e 300 s de conexão/leitura no v1, 30 s no gateway, 300 s no total, 15 s do /auth, 30 s do /integracao, 30 s do teste do painel da 13b: aqui 3 s). */
	public static final PrazosDaEmpresa PRAZOS = new PrazosDaEmpresa(Duration.ofSeconds(1), Duration.ofSeconds(2),
			Duration.ofSeconds(2), Duration.ofSeconds(4), Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(3));

	@TestConfiguration
	public static class Duplos13a {

		@Bean
		@Primary
		AmbienteDoProcesso ambienteDeTeste(ConfigurableEnvironment env) {
			return new AmbienteDeTeste(env);
		}

		@Bean
		@Primary
		EsperaDaNovaTentativaDeTeste esperaDaNovaTentativa() {
			return new EsperaDaNovaTentativaDeTeste();
		}

		@Bean
		@Primary
		PrazosDaEmpresa prazosDaEmpresa(ConfigurableEnvironment env) {
			// teste.prazos.fator: as classes de carga (dezenas de pedidos TLS simultâneos) alargam os prazos curtos sem mexer nos demais
			int fator = env.getProperty("teste.prazos.fator", Integer.class, 1);
			return fator == 1 ? PRAZOS : new PrazosDaEmpresa(PRAZOS.conexao().multipliedBy(fator), PRAZOS.leituraSincrono().multipliedBy(fator),
					PRAZOS.leituraGateway().multipliedBy(fator), PRAZOS.total().multipliedBy(fator), PRAZOS.auth().multipliedBy(fator),
					PRAZOS.integracao().multipliedBy(fator), PRAZOS.teste().multipliedBy(fator));
		}

		@Bean
		@Primary
		TlsDaEmpresa tlsDaEmpresa() {
			return () -> TlsDeTeste.queConfiaNoCertificadoDeTeste();
		}
	}

	/** O síncrono contra a EmpresaFalsa: {@code ATENDIMENTO_LLM_URL = <falsa>/base} mais as variáveis extras (NOME=valor). */
	public static void sincrono(DynamicPropertyRegistry registro, String... extras) {
		sincronoCom(registro, EmpresaFalsa.compartilhada().url() + "/base", extras);
	}

	public static void sincronoCom(DynamicPropertyRegistry registro, String url, String... extras) {
		var vars = new java.util.LinkedHashMap<String, String>();
		vars.put("ATENDIMENTO_LLM_URL", url);
		for (String e : extras) {
			int i = e.indexOf('=');
			vars.put(e.substring(0, i), e.substring(i + 1));
		}
		vars.forEach((k, v) -> registro.add(AmbienteDeTeste.PREFIXO + k, () -> v));
	}

	protected final EmpresaFalsa falsa = EmpresaFalsa.compartilhada();
	protected final GatewayFalso gwFalso = GatewayFalso.compartilhado();

	@Autowired
	protected EmpresaDoAtendimentoReal real;
	@Autowired
	protected ClienteDoEndpoint clienteEndpoint;
	@Autowired
	protected ClienteDoGateway clienteGateway;
	@Autowired
	protected TokenDoGateway tokenDoGateway;
	@Autowired
	protected EsperasDoGateway esperas;
	@Autowired
	protected EsperaDaNovaTentativaDeTeste esperaDaNovaTentativa;
	@Autowired
	protected ConfigDaEmpresa configDaEmpresa;

	@BeforeEach
	void prepararEmpresa() {
		assertThat(falsa.url()).startsWith("http://127.0.0.1:");
		assertThat(gwFalso.url()).startsWith("https://127.0.0.1:");
		assertThat(empresa).as("nas classes da 13a a empresa é a real").isNull();
		falsa.zerar();
		gwFalso.zerar();
		esperaDaNovaTentativa.zerar();
		esperas.zerar();
		tokenDoGateway.zerar();
	}

	@AfterEach
	void soltarFalsas() {
		gwFalso.religar();
		falsa.zerar();
		gwFalso.zerar();
	}

	// --- chamadas diretas à empresa real ---

	protected Resultado chamar(Map<String, Object> pedido) {
		return real.chamar(pedido, 77L);
	}

	protected CompletableFuture<Resultado> chamarEmSegundoPlano(Map<String, Object> pedido, long conversaId) {
		return CompletableFuture.supplyAsync(() -> real.chamar(pedido, conversaId), command -> Thread.ofVirtual().start(command));
	}

	protected static Resultado esperarResultado(CompletableFuture<Resultado> f) {
		try {
			return f.get(30, java.util.concurrent.TimeUnit.SECONDS);
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- o callback pelo MockMvc ---

	protected MvcResult retorno(String corpo, String token) throws Exception {
		return mvc.perform(MockMvcRequestBuilders.post("/gateway/retorno").header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON).content(corpo)).andReturn();
	}

	protected MvcResult retorno(String corpo) throws Exception {
		return retorno(corpo, GatewayFalso.RETORNO_TOKEN);
	}

	protected static SSLContext confiante() {
		return TlsDeTeste.queConfiaNoCertificadoDeTeste();
	}
}
