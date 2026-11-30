package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.equipe.provisionamento.PropriedadesDaConta;

/**
 * CAU3.3 (spec U3): o responsável de um cliente recém-aprovado, com a grade padrão de {@link PropriedadesDaConta}, vê no menu tudo o que a grade lhe permite usar.
 * Plano e pagamento, Ajuda e Minha conta não dependem de função (o front põe Plano e Ajuda sempre; Minha conta vem aqui). Com as chaves dos relatórios ligada, Relatórios entra.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.relatorios.ativo=true"})
class MenuDoResponsavelTest extends BaseDoPainelDoCliente {

	@Autowired
	private PropriedadesDaConta propriedades;

	@Test
	void cau3_3_a_grade_padrao_do_responsavel_leva_tudo_o_que_ele_usa_ao_menu() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", propriedades.grade());
		var corpo = corpo(painelComo(token));
		assertThat(corpo.get("responsavel").asBoolean()).isTrue();
		assertThat(corpo.get("menu").toString())
				.isEqualTo("[\"inicio\",\"indicadores\",\"conversas\",\"esperando\",\"configurar\",\"whatsapp\",\"relatorios\",\"equipe\",\"conta\"]");
	}
}
