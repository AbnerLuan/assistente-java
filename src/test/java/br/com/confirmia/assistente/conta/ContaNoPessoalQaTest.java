package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.TesteBase;

/** QA da C1 (CAC.25, D21): no perfil PESSOAL nenhuma rota da conta existe, com ou sem sessao. */
class ContaNoPessoalQaTest extends TesteBase {

	@Test
	void c1_as_rotas_da_conta_e_da_equipe_sobre_clientes_nao_existem_no_pessoal() {
		for (String rota : List.of("/api/conta", "/api/conta/termos", "/api/conta/termos/termos-de-uso/1", "/api/conta/aceites")) {
			for (String token : new String[]{null, tokenDoDono()}) {
				var pedido = MockMvcRequestBuilders.get(rota);
				if (token != null) {
					pedido.header("Authorization", "Bearer " + token);
				}
				var r = ForaDoContexto.chamar(() -> chamar(pedido));
				assertThat(status(r)).as("GET " + rota + (token == null ? " sem token" : " com o token do dono")).isEqualTo(404);
			}
		}
		for (String[] rota : new String[][]{{"/api/conta/aceites", "{\"documentos\":[]}"}, {"/api/equipe/clientes", "{}"},
				{"/api/equipe/clientes/1/aceites", "{}"}}) {
			var pedido = MockMvcRequestBuilders.post(rota[0]).header("Authorization", "Bearer " + tokenDoDono()).contentType(MediaType.APPLICATION_JSON)
					.content(rota[1]);
			var r = ForaDoContexto.chamar(() -> chamar(pedido));
			assertThat(status(r)).as("POST " + rota[0]).isIn(404, 405);
		}
	}
}
