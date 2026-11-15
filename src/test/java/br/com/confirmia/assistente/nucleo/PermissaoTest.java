package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CA01.2: o conferir_permissao do Python para a função logs, nível ver. */
class PermissaoTest extends TesteBase {

	@ParameterizedTest
	@ValueSource(strings = { "/api/logs", "/api/logs/origens" })
	void ca01_2_403_sem_a_funcao_200_com_ela_e_com_o_dono(String rota) {
		semear(momento(0), "INFO", "o", "m");
		long semFuncao = criarUsuario("semfuncao", Map.of());
		long outras = criarUsuario("outras", Map.of("numeros", "editar", "custos", "ver", "conversas", "editar"));
		long comLogs = criarUsuario("comlogs", Map.of("logs", "ver"));
		for (long id : new long[] { semFuncao, outras }) {
			var r = chamar(pedido(rota, tokenDoUsuario(id)));
			assertThat(status(r)).isEqualTo(403);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"logs\"}");
		}
		assertThat(status(chamar(pedido(rota, tokenDoUsuario(comLogs))))).isEqualTo(200);
		assertThat(status(chamar(pedido(rota, tokenDoDono())))).isEqualTo(200);
	}

	@Test
	void ca01_2_403_nao_vaza_conteudo_dos_logs() {
		semear(momento(0), "ERROR", "o", "CONTEUDO-SECRETO-DO-LOG", "tb-secreto");
		long id = criarUsuario("semfuncao", Map.of());
		var r = pegar(tokenDoUsuario(id), "busca", "CONTEUDO");
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).doesNotContain("SECRETO");
	}

	@Test
	void ca01_2_permissao_gravada_a_mao_de_outra_funcao_ou_com_nivel_que_a_funcao_nao_tem_nao_da_acesso() {
		long outra = criarUsuario("x", Map.of("funcao_que_nao_existe", "ver"));
		assertThat(status(pegar(tokenDoUsuario(outra)))).isEqualTo(403);
		// logs só tem o nível ver: um "editar" gravado a mão não vale nada
		long editar = criarUsuario("y", Map.of("logs", "editar"));
		assertThat(status(pegar(tokenDoUsuario(editar)))).isEqualTo(403);
	}

	@Test
	void ca01_2_usuario_a_trocar_a_senha_nao_le_logs() {
		long trocar = criarUsuario("trocar", Map.of("logs", "ver"), 1, 1, 1);
		var r = pegar(tokenDoUsuario(trocar));
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"trocar_senha\"}");
	}

	@Test
	void ca01_2_a_permissao_e_lida_do_banco_a_cada_pedido() {
		long id = criarUsuario("ana", Map.of("logs", "ver"));
		String token = tokenDoUsuario(id);
		assertThat(status(pegar(token))).isEqualTo(200);
		jdbc.sql("DELETE FROM painel_permissao WHERE usuario_id = ?").param(id).update();
		assertThat(status(pegar(token))).isEqualTo(403);
	}

	@Test
	void ca01_2_403_vem_antes_do_422() {
		long id = criarUsuario("semfuncao", Map.of());
		assertThat(status(pegar(tokenDoUsuario(id), "limite", "0"))).isEqualTo(403);
	}
}
