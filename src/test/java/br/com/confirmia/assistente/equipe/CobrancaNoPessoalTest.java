package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.ReguaDaCobranca;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * Spec A, CAA.11: no PESSOAL nada da cobrança roda: nenhum bean existe e todas as rotas desta spec dão o {@code 404} de sempre, mesmo para o dono da equipe.
 */
class CobrancaNoPessoalTest extends TesteDaEquipe {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void caa11_nenhum_bean_da_cobranca_existe_no_pessoal() {
		assertThat(contexto.getBeanNamesForType(Cobranca.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(ReguaDaCobranca.class)).isEmpty();
	}

	@Test
	void caa11_todas_as_rotas_da_cobranca_dao_404_no_pessoal() {
		String token = tokenDoDonoDaEquipe();
		for (String[] rota : List.of(new String[]{"GET", "/api/equipe/planos"}, new String[]{"POST", "/api/equipe/planos"},
				new String[]{"PATCH", "/api/equipe/planos/x"},
				new String[]{"POST", "/api/equipe/planos/x/precos"}, new String[]{"GET", "/api/equipe/planos/x/assinaturas"},
				new String[]{"GET", "/api/equipe/clientes/1/cobranca"},
				new String[]{"POST", "/api/equipe/clientes/1/assinatura"}, new String[]{"POST", "/api/equipe/clientes/1/assinatura/condicoes"},
				new String[]{"POST", "/api/equipe/clientes/1/assinatura/condicoes/1/encerrar"},
				new String[]{"POST", "/api/equipe/clientes/1/pagamentos/manual"},
				new String[]{"POST", "/api/equipe/clientes/1/assinatura/suspender"}, new String[]{"POST", "/api/equipe/clientes/1/assinatura/reativar"},
				new String[]{"POST", "/api/equipe/clientes/1/assinatura/cancelar"}, new String[]{"GET", "/api/equipe/cobranca/previa"},
				new String[]{"POST", "/api/equipe/clientes/1/assinatura/asaas"}, new String[]{"POST", "/api/equipe/clientes/1/assinatura/asaas/sincronizar"},
				new String[]{"POST", "/api/equipe/clientes/1/assinatura/asaas/cartao"}, new String[]{"PATCH", "/api/equipe/clientes/1/assinatura"},
				new String[]{"POST", "/api/conta/cobranca/cartao"},
				new String[]{"GET", "/api/conta/cobranca"}, new String[]{"POST", "/api/asaas/webhook"})) {
			var r = pedirFora(rota[0], rota[1], token, rota[0].equals("GET") ? null : "{\"motivo\":\"abc\"}");
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(404);
		}
	}
}
