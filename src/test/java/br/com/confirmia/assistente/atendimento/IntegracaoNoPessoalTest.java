package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.nucleo.TesteBase;

/** CA13.43 no contexto PESSOAL: as duas rotas dão 404 com e sem token, até para o dono, e os beans da 13b não existem. */
class IntegracaoNoPessoalTest extends TesteBase {

	@Autowired
	ApplicationContext contexto;

	private MvcResult get(String token) {
		return chamar(pedido("/api/atendimento/integracao", token));
	}

	private MvcResult post(String token) {
		var b = MockMvcRequestBuilders.post("/api/atendimento/integracao/testar");
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		return chamar(b);
	}

	private void naoExiste(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(404);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Not Found");
	}

	// port: test_spec17_integracao.py::test_ca17_7_pessoal_404_nas_tres_rotas_com_e_sem_token / test_ca17_7_pessoal_funcao_gravada_no_banco_nao_vale / test_ca17_7_pessoal_contrato_404_ate_para_o_master
	@Test
	void ca13_43_no_pessoal_as_duas_rotas_dao_404_com_e_sem_token_ate_para_o_dono_e_a_funcao_gravada_nao_vale() {
		for (String token : new String[] { null, "lixo", tokenDoDono(), tokenDoUsuario(criarUsuario("sem-nada", Map.of())),
				tokenDoUsuario(criarUsuario("integrador", Map.of("atendimento_integracao", "editar"))) }) {
			naoExiste(get(token));
			naoExiste(post(token));
		}
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '%integracao%'").query(Long.class).single()).isZero();
	}

	@Test
	void ca13_43_no_pessoal_os_beans_da_13b_nao_existem() {
		for (Class<?> tipo : new Class<?>[] { ComandosDoColaborador.class, IntegracaoDoPainel.class, IntegracaoController.class, ControleDoTesteDaEmpresa.class,
				ErroParaOPainel.class, ExplicacaoDoErro.class, PedidoDeTeste.class }) {
			assertThat(contexto.getBeansOfType(tipo)).as(tipo.getSimpleName()).isEmpty();
		}
	}
}
