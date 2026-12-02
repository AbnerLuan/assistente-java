package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.equipe.provisionamento.PropriedadesDaConta;
import br.com.confirmia.assistente.base.limites.PropriedadesDosLimites;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.FuncoesDoCliente;

/** D16 (spec P, P4): os perfis prontos são os da spec, sem função técnica; o catálogo, o padrão da conta e o limite padrão trazem a função e o teto novos. Sem banco. */
class PerfisDaEquipeTest {

	@Test
	void d16_recepcao_e_gestao_sao_exatamente_as_da_spec() {
		assertThat(PerfisDaEquipe.grade("recepcao")).containsExactlyInAnyOrderEntriesOf(Map.of("atendimento_conversas", "editar", "atendimento_envio", "editar",
				"atendimento_fila", "ver", "atendimento_bloqueios", "ver", "atendimento_indicadores", "ver", "agenda", "editar"));
		var gestao = PerfisDaEquipe.grade("gestao");
		assertThat(gestao).containsAllEntriesOf(PerfisDaEquipe.grade("recepcao").entrySet().stream().filter(e -> !e.getKey().equals("atendimento_bloqueios"))
				.collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
		assertThat(gestao).containsEntry("cliente_config", "editar").containsEntry("numeros", "editar").containsEntry("atendimento_bloqueios", "editar");
	}

	/** CAG3.7 (DAG3.1): a Recepção e a Gestão operam o calendário; a V46 deu a mesma função aos usuários de hoje, e eles seguem reconhecidos. */
	@Test
	void cag3_7_recepcao_e_gestao_ganham_agenda_editar_e_o_responsavel_do_padrao_tambem() {
		assertThat(PerfisDaEquipe.grade("recepcao")).containsEntry("agenda", "editar");
		assertThat(PerfisDaEquipe.grade("gestao")).containsEntry("agenda", "editar");
		assertThat(PerfisDaEquipe.perfilDe(PerfisDaEquipe.grade("recepcao"))).isEqualTo("recepcao");
		assertThat(PerfisDaEquipe.perfilDe(PerfisDaEquipe.grade("gestao"))).isEqualTo("gestao");
		assertThat(FuncoesDoCliente.tecnica("agenda")).as("agenda não é função técnica").isFalse();
		assertThat(new PropriedadesDaConta(java.util.List.of("numeros:editar", "agenda:editar"), java.util.List.of("estetica"), false,
				"https://app.deuretorno.com.br")
				.grade()).containsEntry("agenda", "editar");
	}

	@Test
	void d5_nenhum_perfil_leva_funcao_tecnica_nem_a_equipe_nem_a_exclusao() {
		for (String perfil : PerfisDaEquipe.CONCEDIVEIS) {
			for (String funcao : PerfisDaEquipe.grade(perfil).keySet()) {
				assertThat(FuncoesDoCliente.tecnica(funcao)).as(perfil + " " + funcao).isFalse();
				assertThat(CatalogoDePermissoes.FUNCOES).containsKey(funcao);
			}
			assertThat(PerfisDaEquipe.grade(perfil)).doesNotContainKeys("cliente_equipe", "atendimento_exclusao");
		}
	}

	@Test
	void d16_o_perfil_se_le_da_grade_e_o_responsavel_e_quem_tem_atendimento_exclusao_editar() {
		assertThat(PerfisDaEquipe.perfilDe(PerfisDaEquipe.grade("recepcao"))).isEqualTo("recepcao");
		assertThat(PerfisDaEquipe.perfilDe(PerfisDaEquipe.grade("gestao"))).isEqualTo("gestao");
		assertThat(PerfisDaEquipe.perfilDe(Map.of("atendimento_exclusao", "editar"))).isEqualTo("responsavel");
		assertThat(PerfisDaEquipe.perfilDe(Map.of("atendimento_exclusao", "ver"))).isEqualTo("personalizado");
		assertThat(PerfisDaEquipe.perfilDe(Map.of())).isEqualTo("personalizado");
		assertThatThrownBy(() -> PerfisDaEquipe.grade("responsavel")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void d16_cabe_em_confere_funcao_e_nivel() {
		var gestao = PerfisDaEquipe.grade("gestao");
		assertThat(PerfisDaEquipe.cabeEm(PerfisDaEquipe.grade("recepcao"), gestao)).isTrue();
		assertThat(PerfisDaEquipe.cabeEm(gestao, PerfisDaEquipe.grade("recepcao"))).isFalse();
		assertThat(PerfisDaEquipe.cabeEm(Map.of("numeros", "editar"), Map.of("numeros", "ver"))).isFalse();
		assertThat(PerfisDaEquipe.cabeEm(Map.of("numeros", "ver"), Map.of("numeros", "editar"))).isTrue();
		assertThat(PerfisDaEquipe.cabeEm(Map.of(), Map.of())).isTrue();
	}

	@Test
	void d16_cliente_equipe_e_funcao_so_do_atendimento_com_as_rotas_da_equipe_e_do_convite() {
		var f = CatalogoDePermissoes.FUNCOES.get("cliente_equipe");
		assertThat(f.perfis()).containsExactly("ATENDIMENTO");
		assertThat(f.ver()).extracting(Object::toString).containsExactly("GET /api/cliente/usuarios");
		assertThat(f.editar()).extracting(Object::toString).containsExactly("POST /api/cliente/usuarios", "PUT /api/cliente/usuarios/{id}",
				"POST /api/cliente/usuarios/{id}/senha", "POST /api/cliente/usuarios/{id}/convite", "DELETE /api/cliente/usuarios/{id}/convite");
		assertThat(FuncoesDoCliente.tecnica("cliente_equipe")).isFalse();
		assertThat(CatalogoDePermissoes.funcoesDoPerfil("PESSOAL")).doesNotContain("cliente_equipe");
	}

	@Test
	void d16_o_padrao_da_conta_da_ao_responsavel_a_equipe_e_o_limite_padrao_e_3() {
		var padrao = new PropriedadesDaConta(java.util.List.of("numeros:editar", "cliente_equipe:editar"), java.util.List.of("estetica"), false,
				"https://app.deuretorno.com.br");
		assertThat(padrao.grade()).containsEntry("cliente_equipe", "editar");
		assertThat(PropriedadesDosLimites.valoresDeSempre().padrao().usuarios()).isEqualTo(3);
		assertThatThrownBy(() -> new PropriedadesDaConta(java.util.List.of("cliente_equipe:apagar"), java.util.List.of("estetica"), false,
				"https://app.deuretorno.com.br"))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
