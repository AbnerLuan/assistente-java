package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** Spec C, C1, CAC.3 (revisor R2): a sessão de acesso em modo {@code ver} também recebe 403 "master" (e não "somente_leitura") nas rotas de criação da equipe. */
class CriacaoDePorAcessoEmModoVerTest extends BaseDaConta {

	@Test
	void sessao_de_acesso_em_modo_ver_recebe_403_master_ao_criar_cliente_e_ao_registrar_aceite() {
		var alvo = criarCliente("Alvo", "alvo.ver@exemplo.com.br");
		var acesso = enviar("POST", "/api/equipe/clientes/" + alvo.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "ver", "motivo", "suporte do teste"));
		assertThat(status(acesso)).as(texto(acesso)).isEqualTo(201);
		String token = corpo(acesso).get("token").asString();
		var criar = enviar("POST", "/api/equipe/clientes", token, corpoDoCliente("Via acesso", "estetica", "Y", "via.ver@exemplo.com.br"));
		assertThat(status(criar)).isEqualTo(403);
		assertThat(detalhe(criar)).isEqualTo("master");
		var aceite = enviar("POST", "/api/equipe/clientes/" + alvo.clienteId() + "/aceites", token,
				json("documento", "contrato-de-servico", "versao", "1", "evidencia", "via acesso"));
		assertThat(status(aceite)).isEqualTo(403);
		assertThat(detalhe(aceite)).isEqualTo("master");
	}
}
