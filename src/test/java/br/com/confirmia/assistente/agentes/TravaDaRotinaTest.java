package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * CA11b.1 (D13, regra do dono): nenhum envio, nenhuma consulta e nenhum script sai do loopback. O AfterEach da
 * {@link BaseDaRotina} confere, em todo teste da rotina, que cada sendText esta na EvolutionFalsa e vai so ao dono sintetico pelo
 * numero principal, e cada pedido a Central esta na CentralFalsa. Aqui: as URLs do contexto (spec 20: o metodo sobre o script de paridade saiu com ele).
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
}
