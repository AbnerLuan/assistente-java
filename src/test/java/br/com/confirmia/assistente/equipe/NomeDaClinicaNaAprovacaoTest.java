package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;

/**
 * Spec Q1, A1 (CAQ1.1): o cliente nasce com o nome da pessoa e, ao aprovar, passa a se chamar como a clínica do formulário; o painel e a ficha da equipe mostram o nome da clínica. O
 * cliente criado pela equipe (sem formulário) mantém o nome que a equipe deu: a função do banco só troca o nome de cliente de autocadastro aprovado.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class NomeDaClinicaNaAprovacaoTest extends BaseDaAtivacao {

	private String nomeNoPainel(String sessao) {
		var r = obter("/api/cliente/painel", sessao);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r).get("cliente").get("nome").asString();
	}

	@Test
	void caq1_1_aprovar_poe_o_nome_da_clinica_no_cliente_e_o_painel_mostra_ele() {
		var p = novoPendente("ana.souza@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		garantirOPlanoDaAprovacao();
		// antes da aprovação o cliente ainda tem o nome da pessoa (o do cadastro)
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("Dra. Ana");

		var r = aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);

		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("Clínica Aurora");
		assertThat(nomeNoPainel(p.sessao())).isEqualTo("Clínica Aurora");
		// o nome da pessoa segue sendo o do usuário (a saudação "Olá, Ana." lê dele), e não aparece como nome da clínica
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM painel_usuario WHERE id = " + p.usuarioId())).isEqualTo("Dra. Ana");
		var ficha = obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe());
		assertThat(status(ficha)).as(texto(ficha)).isEqualTo(200);
		assertThat(corpo(ficha).get("nome").asString()).isEqualTo("Clínica Aurora");
	}

	@Test
	void caq1_1_recusar_nao_troca_o_nome_do_cliente() {
		var p = novoPendente("bia@clinica.com.br");
		preencherEEnviar(p, "Clínica Boreal");
		assertThat(status(recusar(p.clienteId(), "motivo de teste"))).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isNotEqualTo("Clínica Boreal");
	}

	@Test
	void caq1_1_quebra_cliente_criado_pela_equipe_mantem_o_nome_dado_pela_equipe() {
		var criado = criarCliente("Clínica da Equipe", "equipe@clinica.com.br");
		boolean trocou = Boolean.TRUE.equals(escalarNaCamada(Boolean.class, "SELECT equipe.nomear_cliente_da_clinica(?, 'Outro Nome')", criado.clienteId()));
		assertThat(trocou).as("origem equipe: a função não troca").isFalse();
		assertThat(escalarNoCliente(criado.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("Clínica da Equipe");
	}

	@Test
	void caq1_1_quebra_cliente_pendente_ou_nome_vazio_nao_e_trocado() {
		var p = novoPendente("caio@clinica.com.br");
		preencherEEnviar(p, "Clínica Caio");
		assertThat(escalarNaCamada(Boolean.class, "SELECT equipe.nomear_cliente_da_clinica(?, 'Clínica Caio')", p.clienteId())).as("ainda pendente").isFalse();
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("Dra. Ana");
		garantirOPlanoDaAprovacao();
		assertThat(status(aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		assertThat(escalarNaCamada(Boolean.class, "SELECT equipe.nomear_cliente_da_clinica(?, '   ')", p.clienteId())).as("nome vazio").isFalse();
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("Clínica Caio");
	}

	@Test
	void caq1_1_quebra_fora_da_camada_da_equipe_nao_troca_o_nome() {
		var p = novoPendente("duda@clinica.com.br");
		preencherEEnviar(p, "Clínica Duda");
		garantirOPlanoDaAprovacao();
		assertThat(status(aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		// sessão do cliente, sem a camada da equipe: a função recusa (false) e o nome fica como a aprovação deixou
		boolean trocou = Boolean.TRUE
				.equals(escalarNoCliente(p.clienteId(), Boolean.class, "SELECT equipe.nomear_cliente_da_clinica(?, 'Nome Invasor')", p.clienteId()));
		assertThat(trocou).as("fora da camada da equipe a função não troca").isFalse();
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT nome FROM cliente")).isEqualTo("Clínica Duda");
	}
}
