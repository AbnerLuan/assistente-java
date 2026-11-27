package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** O contexto inteiro do PESSOAL (perfil padrão dos testes) com a chave da VE ligada: nenhum bean da fatia e as duas rotas não existem. */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class PessoalNaoEAfetadoTest extends TesteBase {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void VE_PESSOAL_com_a_chave_ligada_as_rotas_da_fatia_nao_existem_e_nao_ha_bean() {
		assertThat(contexto.getBeanNamesForType(ModelosDeNicho.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(AplicacaoDoModelo.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(RegrasDoNicho.class)).isEmpty();
		assertThat(status(chamar(pedido("/api/atendimento/nichos", tokenDoDono())))).isIn(403, 404);
		var r = chamar(MockMvcRequestBuilders.post("/api/atendimento/numeros/1/modelo").header("Authorization", "Bearer " + tokenDoDono())
				.contentType("application/json").content("{\"nicho\":\"estetica\"}"));
		assertThat(status(r)).isIn(403, 404);
	}
}
