package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;
import tools.jackson.databind.JsonNode;

/**
 * Spec X, lote 2 (DXL2.3, CAXL2.2): as duas fichas da equipe (a do cadastro e a do cliente) trazem a lista das seis etapas da ativação, e a marcação pela rota nova aparece nas duas.
 */
@TestPropertySource(properties = "assistente.suporte.ativo=true")
class FichaComAtivacaoTest extends BaseDaAtivacao {

	private Pendente aprovado() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		assertThat(status(aprovar(p.clienteId()))).isEqualTo(200);
		return p;
	}

	private static java.util.List<String> estados(JsonNode lista) {
		var s = new java.util.ArrayList<String>();
		lista.forEach(e -> s.add(e.get("estado").asString()));
		return s;
	}

	@Test
	void as_duas_fichas_trazem_as_seis_etapas_e_a_marcacao_da_equipe_aparece_nas_duas() {
		var p = aprovado();
		var doCadastro = corpo(obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe())).get("ativacao");
		var doCliente = corpo(obter("/api/equipe/suporte/clientes/" + p.clienteId(), tokenDaEquipe())).get("ativacao");
		assertThat(doCadastro).hasSize(6);
		assertThat(doCadastro.get(0).get("etapa").asString()).isEqualTo("cadastro_aprovado");
		assertThat(estados(doCadastro)).containsExactly("feito", "falta", "falta", "falta", "falta", "falta");
		assertThat(estados(doCliente)).isEqualTo(estados(doCadastro));

		var r = enviar("PUT", "/api/equipe/clientes/" + p.clienteId() + "/ativacao/etapas/conversa_de_ativacao", tokenDaEquipe(),
				"{\"estado\":\"andamento\",\"marcada_para\":\"2026-12-10T14:30:00-03:00\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		for (String rota : new String[]{"/api/equipe/cadastros/", "/api/equipe/suporte/clientes/"}) {
			var lista = corpo(obter(rota + p.clienteId(), tokenDaEquipe())).get("ativacao");
			assertThat(lista.get(2).get("etapa").asString()).isEqualTo("conversa_de_ativacao");
			assertThat(lista.get(2).get("estado").asString()).isEqualTo("andamento");
			assertThat(lista.get(2).get("marcada_para").asString()).startsWith("2026-12-10T17:30");
		}
	}
}
