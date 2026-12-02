package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.FuncoesDoCliente;

/** CA04.11 no perfil ATENDIMENTO (outro contexto) e a função de painel {@code agenda} da AG3 (DAG3.1, CAG3.7 e CAG3.17). */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class CatalogoDePermissoesAtendimentoTest extends CatalogoDePermissoesBase {

	private static final String BASE = "/api/cliente/agenda";

	@Test
	void cag3_17_a_funcao_agenda_e_so_do_atendimento_nao_e_tecnica_e_liga_cada_rota_ao_nivel_certo() {
		var f = CatalogoDePermissoes.FUNCOES.get("agenda");
		assertThat(f.rotulo()).isEqualTo("Agenda");
		assertThat(f.perfis()).containsExactly("ATENDIMENTO");
		assertThat(f.niveis()).containsExactly("ver", "editar");
		assertThat(FuncoesDoCliente.tecnica("agenda")).isFalse();
		assertThat(CatalogoDePermissoes.funcoesDoPerfil("PESSOAL")).doesNotContain("agenda");
		for (String leitura : List.of("GET " + BASE, "GET " + BASE + "/compromissos", "GET " + BASE + "/bloqueios", "GET " + BASE + "/horarios",
				"GET " + BASE + "/hoje")) {
			String[] partes = leitura.split(" ");
			assertThat(CatalogoDePermissoes.exigencia(partes[0], partes[1])).as(leitura).containsExactly("agenda", "ver");
		}
		for (String escrita : List.of("POST " + BASE + "/compromissos/previa", "POST " + BASE + "/compromissos", "POST " + BASE + "/compromissos/{id}/mover",
				"POST " + BASE + "/compromissos/{id}/cancelar", "POST " + BASE + "/compromissos/{id}/aprovar", "POST " + BASE + "/compromissos/{id}/confirmar",
				"POST " + BASE + "/compromissos/{id}/atendido", "POST " + BASE + "/compromissos/{id}/falta", "POST " + BASE + "/bloqueios/previa",
				"POST " + BASE + "/bloqueios",
				"DELETE " + BASE + "/bloqueios/{id}")) {
			String[] partes = escrita.split(" ");
			assertThat(CatalogoDePermissoes.exigencia(partes[0], partes[1])).as(escrita).containsExactly("agenda", "editar");
		}
		// configurar a agenda segue em cliente_config (AG2)
		assertThat(CatalogoDePermissoes.exigencia("PUT", BASE + "/configuracao")).containsExactly("cliente_config", "editar");
	}

	@Test
	void cag3_17_o_dono_ve_a_agenda_na_grade_do_eu_com_os_dois_niveis() {
		var eu = corpo(obter("/api/eu", tokenDoDonoComIat()));
		assertThat(eu.get("permissoes").get("agenda").asString()).isEqualTo("editar");
		boolean achou = false;
		for (var f : eu.get("funcoes")) {
			if (f.get("funcao").asString().equals("agenda")) {
				achou = true;
				assertThat(f.get("rotulo").asString()).isEqualTo("Agenda");
				assertThat(Map.of("n", f.get("niveis").toString())).containsEntry("n", "[\"ver\",\"editar\"]");
			}
		}
		assertThat(achou).isTrue();
	}
}
