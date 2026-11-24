package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CA02.5 no PESSOAL: o pessoal nunca opera as instâncias atend-* (a Evolution é compartilhada com o atendimento). */
class PerfilDeNumerosPessoalTest extends NumerosComEvolution {

	static final String OUTRO_PERFIL = "A conexão deste número é do outro perfil: esta instalação não a opera";

	@ParameterizedTest
	@ValueSource(strings = {"atend-x", "atend-joao", "atend-"})
	void ca02_5_cadastrar_atend_no_pessoal_da_422_com_o_texto_do_python_sem_gravar_nem_chamar_a_evolution(String inst) {
		var r = cadastrar(inst, "X");
		espera(r, 422, "Conexões atend-* são do atendimento: use outro identificador");
		assertThat(contarNumeros()).isEqualTo(1);
		assertThat(evo.pedidos()).isEmpty();
		// port: test_spec04_prefixo_atend_recusado_no_pessoal_422
	}

	@Test
	void ca02_5_atend_no_meio_do_nome_nao_e_do_atendimento() {
		assertThat(status(cadastrar("x-atend-y", "X"))).isEqualTo(201);
		assertThat(status(cadastrar("atend", "X"))).isEqualTo(201);
		assertThat(status(cadastrar("atend_x", "X"))).isEqualTo(201);
	}

	@Test
	void ca02_5_operar_numero_do_outro_perfil_da_409_nas_4_rotas_sem_chamar_a_evolution() {
		long id = semearNumero("atend-b");
		evo.instancia("atend-b", "open", JID_DO_BOT);
		var antes = todosOsNumeros();
		for (MvcResultSupplier rota : new MvcResultSupplier[]{() -> sincronizar(id), () -> consultarStatus(id),
				() -> desconectar(id), () -> delete(id)}) {
			espera(rota.chamar(), 409, OUTRO_PERFIL);
		}
		assertThat(todosOsNumeros()).isEqualTo(antes);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(evo.instancias()).containsKey("atend-b");
	}

	@Test
	void ca02_5_o_409_do_outro_perfil_vem_antes_do_409_de_conversas_e_de_principal() {
		long id = semearNumero("atend-b");
		semearConversa(id, JID_DO_BOT);
		espera(delete(id), 409, OUTRO_PERFIL);
		assertThat(linha(id)).isNotNull();
		jdbc.sql("UPDATE numero SET principal = FALSE WHERE id = ?").param(idDoPrincipal).update();
		jdbc.sql("UPDATE numero SET principal = TRUE, instancia = 'atend-p' WHERE id = ?").param(id).update();
		espera(delete(id), 409, OUTRO_PERFIL);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_5_o_patch_acha_o_numero_do_outro_perfil_e_atualiza_sem_chamar_a_evolution() {
		long id = semearNumero("atend-b");
		var r = patch(id, corpoJson("apelido", "Novo nome"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("apelido").asString()).isEqualTo("Novo nome");
		assertThat(linha(id).get("apelido")).isEqualTo("Novo nome");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_5_o_principal_do_pessoal_e_os_outros_do_pessoal_continuam_operaveis() {
		long id = semearNumero("b");
		evo.instancia("b", "open", JID_DO_BOT);
		assertThat(status(sincronizar(id))).isEqualTo(200);
		assertThat(status(consultarStatus(id))).isEqualTo(200);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(status(delete(id))).isEqualTo(200);
	}

	@FunctionalInterface
	interface MvcResultSupplier {

		org.springframework.test.web.servlet.MvcResult chamar();
	}
}
