package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.equipe.provisionamento.PropriedadesDaConta;

/** CAR.7 (spec R, D9): o responsável criado pela C1, com a grade padrão de {@code assistente.conta.permissoes-do-responsavel}, lista, vê a prévia e emite. */
class ResponsavelDosRelatoriosTest extends BaseDosRelatorios {

	@Autowired
	private PropriedadesDaConta conta;

	@Test
	void car7_o_responsavel_com_a_grade_padrao_lista_ve_a_previa_e_emite() {
		assertThat(conta.grade()).containsEntry("cliente_relatorio", "editar");
		numeroDoCliente(2, 201, "atend-b1");
		String token = usuarioDoCliente(2, 295, "responsavel.b", conta.grade());
		assertThat(status(obterFora("/api/cliente/relatorios", token))).isEqualTo(200);
		assertThat(status(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", token))).isEqualTo(200);
		assertThat(status(pedirFora("POST", "/api/cliente/relatorios", token, "{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-14\"}"))).isEqualTo(201);
	}
}
