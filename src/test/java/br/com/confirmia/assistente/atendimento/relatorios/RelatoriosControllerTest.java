package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CAR.3, CAR.4, CAR.7 e CAR.8 (spec R, R1): o 422 da spec 15, o emitido que não muda, as permissões (Gestão, Recepção, sessão de acesso em ver e em editar, com a auditoria
 * do cliente) e o {@code Cache-Control: no-store} em toda resposta. Também o item "Relatórios" no menu (CAR.1, lado da chave ligada).
 */
class RelatoriosControllerTest extends BaseDosRelatorios {

	private static final String PERIODO = "{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-14\"}";
	private String gestaoB;
	private String recepcaoB;

	@BeforeEach
	void cenario() {
		gestaoB = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		recepcaoB = usuarioDoCliente(2, USUARIO_RECEPCAO_B, "recepcao.b", recepcao());
		numeroDoCliente(2, 201, "atend-b1");
		conversaComResposta(2, 211, 201, "2026-10-13T20:00:00", 1, "oi");
	}

	@Test
	void car1_o_menu_do_painel_traz_relatorios_so_para_quem_tem_a_funcao() {
		assertThat(corpo(obterFora("/api/cliente/painel", gestaoB)).get("menu").toString()).contains("relatorios");
		assertThat(corpo(obterFora("/api/cliente/painel", recepcaoB)).get("menu").toString()).doesNotContain("relatorios");
	}

	@Test
	void car3_periodo_invalido_da_o_422_da_spec_15_com_detail() {
		var invertido = obterFora("/api/cliente/relatorios/previa?desde=2026-10-14&ate=2026-10-12", gestaoB);
		assertThat(status(invertido)).isEqualTo(422);
		assertThat(corpo(invertido).get("detail").asString()).isEqualTo("desde deve ser igual ou anterior a ate");
		var longo = pedirFora("POST", "/api/cliente/relatorios", gestaoB, "{\"desde\":\"2026-07-01\",\"ate\":\"2026-10-14\"}");
		assertThat(status(longo)).isEqualTo(422);
		assertThat(corpo(longo).get("detail").asString()).contains("no máximo 90 dias");
		assertThat(status(obterFora("/api/cliente/relatorios/previa?desde=ontem&ate=2026-10-12", gestaoB))).isEqualTo(422);
		assertThat(status(pedirFora("POST", "/api/cliente/relatorios", gestaoB, "{\"desde\":\"2026-10-12\"}"))).as("a data que falta").isEqualTo(422);
	}

	@Test
	void car4_o_emitido_guarda_os_numeros_da_emissao_e_a_previa_acompanha_o_banco() {
		var criado = pedirFora("POST", "/api/cliente/relatorios", gestaoB, PERIODO);
		assertThat(status(criado)).isEqualTo(201);
		JsonNode emitido = corpo(criado);
		long id = emitido.get("id").asLong();
		assertThat(emitido.get("tipo").asString()).isEqualTo("periodo");
		assertThat(emitido.get("conteudo").get("numeros").get("atendidas").asLong()).isEqualTo(1);
		assertThat(campo(2, "periodo", "emitido_por")).isEqualTo("usuario:" + USUARIO_GESTAO_B);

		conversaComResposta(2, 212, 201, "2026-10-13T21:00:00", 2, "oi de novo");

		JsonNode lido = corpo(obterFora("/api/cliente/relatorios/" + id, gestaoB));
		assertThat(lido.get("conteudo").get("numeros").get("atendidas").asLong()).as("o emitido não muda").isEqualTo(1);
		assertThat(lido.get("emitido_em").isNull()).isFalse();
		JsonNode previa = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", gestaoB));
		assertThat(previa.get("conteudo").get("numeros").get("atendidas").asLong()).as("a prévia vê a conversa nova").isEqualTo(2);
		assertThat(previa.get("id").isNull()).isTrue();
		JsonNode lista = corpo(obterFora("/api/cliente/relatorios", gestaoB));
		assertThat(lista.size()).isEqualTo(1);
		assertThat(lista.get(0).get("titulo").asString()).startsWith("Período de ");
		assertThat(lido.get("identidade").get("nome_exibicao").asString()).isEqualTo("Clinica Sintetica B");
		assertThat(lido.get("identidade").get("tem_logo").asBoolean()).isFalse();
	}

	@Test
	void car7_recepcao_recebe_403_e_gestao_le_e_emite() {
		for (String url : new String[]{"/api/cliente/relatorios", "/api/cliente/relatorios/previa", "/api/cliente/relatorios/1"}) {
			assertThat(status(obterFora(url, recepcaoB))).as(url).isEqualTo(403);
		}
		assertThat(status(pedirFora("POST", "/api/cliente/relatorios", recepcaoB, PERIODO))).isEqualTo(403);
		assertThat(status(obterFora("/api/cliente/relatorios", gestaoB))).isEqualTo(200);
		assertThat(status(pedirFora("POST", "/api/cliente/relatorios", gestaoB, PERIODO))).isEqualTo(201);
		assertThat(status(obterFora("/api/cliente/relatorios/999999", gestaoB))).as("id que não existe").isEqualTo(404);
	}

	@Test
	void car7_gestao_so_com_ver_le_e_nao_emite() {
		String soVer = usuarioDoCliente(2, 292, "gestao.ver", java.util.Map.of("atendimento_indicadores", "ver", "cliente_relatorio", "ver"));
		assertThat(status(obterFora("/api/cliente/relatorios", soVer))).isEqualTo(200);
		assertThat(status(pedirFora("POST", "/api/cliente/relatorios", soVer, PERIODO))).isEqualTo(403);
	}

	@Test
	void car7_sessao_de_acesso_le_em_ver_e_emite_em_editar_com_a_auditoria_da_equipe() {
		String emVer = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora("/api/cliente/relatorios", emVer))).isEqualTo(200);
		var recusada = pedirFora("POST", "/api/cliente/relatorios", emVer, PERIODO);
		assertThat(status(recusada)).isEqualTo(403);
		assertThat(corpo(recusada).get("detail").asString()).isEqualTo("somente_leitura");
		assertThat(quantos(2, "periodo")).isZero();

		String emEditar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "relatório do teste da clínica"));
		var emitida = pedirFora("POST", "/api/cliente/relatorios", emEditar, PERIODO);
		assertThat(status(emitida)).isEqualTo(201);
		assertThat(campo(2, "periodo", "emitido_por")).startsWith("equipe:");
		assertThat(comoSuperusuario(
				"SELECT login FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'POST' AND rota LIKE '%/relatorios%' ORDER BY id DESC LIMIT 1"))
				.startsWith("equipe:");
	}

	@Test
	void car8_toda_resposta_das_rotas_sai_com_no_store() {
		long id = corpo(pedirFora("POST", "/api/cliente/relatorios", gestaoB, PERIODO)).get("id").asLong();
		var respostas = new org.springframework.test.web.servlet.MvcResult[]{obterFora("/api/cliente/relatorios", gestaoB),
				obterFora("/api/cliente/relatorios/previa", gestaoB), obterFora("/api/cliente/relatorios/" + id, gestaoB),
				pedirFora("POST", "/api/cliente/relatorios", gestaoB, PERIODO), obterFora("/api/cliente/relatorios/999999", gestaoB),
				obterFora("/api/cliente/relatorios/previa?desde=2026-10-14&ate=2026-10-12", gestaoB), obterFora("/api/cliente/relatorios", recepcaoB)};
		for (var r : respostas) {
			assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
		}
	}
}
