package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Spec I3: com {@code assistente.modelo-de-nicho.ativo} desligado (o padrão), as duas rotas do agente respondem 404, como as do modelo do nicho. */
@Timeout(300)
class AgenteDoClienteDesligadoTest extends BaseDoNicho {

	@Test
	void sem_a_chave_do_nicho_as_rotas_do_agente_respondem_404() {
		assertThat(status(get("/api/atendimento/numeros/" + numA + "/agente", tokenDoDono()))).isEqualTo(404);
		assertThat(status(post("/api/atendimento/numeros/" + numA + "/agente/aplicar", tokenDoDono(), "{\"para\":1}"))).isEqualTo(404);
	}
}
