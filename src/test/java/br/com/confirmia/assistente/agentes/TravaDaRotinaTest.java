package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * CA11b.1 (D13, regra do dono): nenhum envio, nenhuma consulta e nenhum script sai do loopback. O AfterEach da
 * {@link BaseDaRotina} confere, em todo teste da rotina, que cada sendText esta na EvolutionFalsa e vai so ao dono sintetico pelo
 * numero principal, e cada pedido a Central esta na CentralFalsa. Aqui: as URLs do contexto e o script de paridade.
 */
@Timeout(120)
class TravaDaRotinaTest extends BaseDaRotina {

	@Test
	void ca11b_1_evolution_central_e_anthropic_do_contexto_sao_so_o_loopback() {
		for (String url : new String[] { env.getProperty("assistente.evolution-url"), env.getProperty("assistente.central.url"),
				env.getProperty("assistente.anthropic.url") }) {
			assertThat(URI.create(url).getHost()).isEqualTo("127.0.0.1");
		}
		assertThat(config.url()).isEqualTo(central.url());
		assertThat(URI.create(central.url()).getHost()).isEqualTo("127.0.0.1");
		assertThat(env.getProperty("assistente.central.numero")).isEqualTo(DONO_NUMERO);
		assertThat(DONO_NUMERO).startsWith("55000000000");
	}

	@Test
	void ca11b_1_a_volta_completa_so_fala_com_as_falsas_e_so_envia_ao_dono() {
		falsa.lembretes.add(item());
		falsa.pendentes.add(rev());
		voltaCompleta();
		assertThat(evo.pedidos()).isNotEmpty();
		assertThat(evo.pedidos()).allSatisfy(p -> assertThat(p.caminho()).startsWith("/message/sendText/"));
		assertThat(central.pedidos()).isNotEmpty();
		assertThat(todosOsEnvios()).extracting(Enviado::number).containsOnly(DONO);
		assertThat(CentralFalsa.compartilhada()).isSameAs(central);
	}

	// D13: o script de paridade da parte b so roda nas portas 19100-19199 e nao le o .env
	@Test
	void ca11b_1_o_script_de_paridade_parte_b_declara_as_portas_e_a_regra_de_recusa() throws Exception {
		Path script = Path.of("scripts/paridade/paridade_central.py");
		assertThat(script).as("scripts/paridade/paridade_central.py (spec 11b, D13)").exists();
		String fonte = Files.readString(script, StandardCharsets.UTF_8);
		assertThat(fonte).contains("--parte").contains("19100").contains("19199").contains("19101").contains("19102").contains("19103")
			.contains("19110").contains("19120").contains("TOTAL DIFERENÇAS");
		assertThat(fonte).doesNotContain("load_dotenv").doesNotContain("dotenv");
	}
}
