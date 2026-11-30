package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAP.14 (spec P, P2, D14): {@code POST /api/cliente/primeiros-passos} com {@code revisei} e {@code dispensar}. "Revisei" é de quem configura a IA; "dispensar" só do responsável
 * ({@code 403 "responsavel"}); os passos aparecem no {@code GET /api/cliente/painel}, cada um conferido nos fatos do próprio cliente (nunca de outro). Sem rede, dados sintéticos.
 */
// Provedor de IA configurado (nuvem): sem ele a IA "não responde" (sem_provedor) e o passo "ia" não fecha
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-sintetica-de-teste"})
class PrimeirosPassosTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/primeiros-passos";

	private String responsavelDeB;
	private String editorDeB;

	@BeforeEach
	void semear() {
		// o responsável: quem apaga dados de contato (D17.5), como o painel o reconhece
		responsavelDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b",
				Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_indicadores", "ver", "atendimento_exclusao", "editar"));
		editorDeB = usuarioDoCliente(2, 291, "rita.b", Map.of("cliente_config", "editar", "atendimento_indicadores", "ver"));
		criarCliente(3, "Clinica Sintetica C", "ativo");
	}

	private String passos(String token) {
		var p = corpo(painelComo(token)).get("primeiros_passos");
		return p.isNull() ? "null" : p.toString();
	}

	private static String passo(String nome, String feito) {
		return "{\"passo\":\"" + nome + "\",\"feito\":" + feito + "}";
	}

	private int registrar(String token, String corpo) {
		return status(pedirFora("POST", ROTA, token, corpo));
	}

	private static void aceitarOTermo(long cliente) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
	}

	@Test
	void cap14_revisei_marca_o_passo_das_instrucoes_e_se_repete_sem_erro() {
		assertThat(passos(responsavelDeB)).contains(passo("instrucoes", "false"));
		assertThat(registrar(editorDeB, "{\"acao\":\"revisei\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).contains(passo("instrucoes", "true"));
		assertThat(registrar(editorDeB, "{\"acao\":\"revisei\"}")).isEqualTo(204);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("1");
	}

	@Test
	void cap14_a_segunda_revisao_nao_muda_o_instante_da_primeira() {
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 15, 9, 0, 0));
		registrar(editorDeB, "{\"acao\":\"revisei\"}");
		String primeiro = comoSuperusuario("SELECT instrucoes_revisadas_em::text FROM painel_do_cliente WHERE tenant_id = 2");
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		registrar(editorDeB, "{\"acao\":\"revisei\"}");
		assertThat(comoSuperusuario("SELECT instrucoes_revisadas_em::text FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo(primeiro);
	}

	@Test
	void cap14_dispensar_esconde_o_cartao_so_do_responsavel_e_para_sempre() {
		assertThat(passos(responsavelDeB)).isNotEqualTo("null");
		assertThat(registrar(responsavelDeB, "{\"acao\":\"dispensar\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).isEqualTo("null");
		assertThat(passos(editorDeB)).as("some para toda a clínica").isEqualTo("null");
		assertThat(registrar(responsavelDeB, "{\"acao\":\"dispensar\"}")).as("idempotente").isEqualTo(204);
		// revisar depois de dispensar não traz o cartão de volta
		assertThat(registrar(editorDeB, "{\"acao\":\"revisei\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).isEqualTo("null");
	}

	@Test
	void cap14_quem_nao_e_o_responsavel_recebe_403_ao_dispensar_e_o_cartao_fica() {
		var r = pedirFora("POST", ROTA, editorDeB, "{\"acao\":\"dispensar\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("responsavel");
		assertThat(passos(editorDeB)).isNotEqualTo("null");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("0");
	}

	@Test
	void cap14_sem_cliente_config_editar_nao_registra_nada() {
		String soVer = usuarioDoCliente(2, 292, "ver.b", Map.of("cliente_config", "ver", "atendimento_exclusao", "editar"));
		for (String acao : List.of("revisei", "dispensar")) {
			var r = pedirFora("POST", ROTA, soVer, "{\"acao\":\"" + acao + "\"}");
			assertThat(status(r)).as(acao).isEqualTo(403);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("cliente_config");
		}
		String semNada = usuarioDoCliente(2, 293, "nada.b", Map.of("atendimento_indicadores", "ver"));
		assertThat(registrar(semNada, "{\"acao\":\"revisei\"}")).isEqualTo(403);
		assertThat(registrar(null, "{\"acao\":\"revisei\"}")).isEqualTo(401);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap14_o_usuario_da_instalacao_recebe_404_e_nada_e_gravado() {
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("cliente_config", "editar", "atendimento_exclusao", "editar"));
		assertThat(registrar(deA, "{\"acao\":\"revisei\"}")).isEqualTo(404);
		assertThat(registrar(deA, "{\"acao\":\"dispensar\"}")).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap14_o_usuario_da_instalacao_sem_cliente_config_recebe_404_e_nao_403() {
		String semFuncao = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("atendimento_indicadores", "ver"));
		assertThat(registrar(semFuncao, "{\"acao\":\"revisei\"}")).isEqualTo(404);
		assertThat(registrar(semFuncao, "{\"acao\":\"dispensar\"}")).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap14_corpo_invalido_da_422_e_nunca_grava() {
		for (String corpo : List.of("{\"acao\":\"apagar\"}", "{\"acao\":\"REVISEI\"}", "{\"acao\":\"\"}", "{\"acao\":null}", "{\"acao\":1}",
				"{\"acao\":[\"revisei\"]}",
				"{}", "{\"acao\":\"revisei\",\"extra\":1}", "{\"acao\":\"revisei\",\"acao2\":\"dispensar\"}", "{\"acao\":\"dispensar\\u0000\"}", "[]",
				"\"revisei\"", "null", "{", "",
				"nao e json", "{\"acao\":\"revisei \"}", "{\"acao\":\"ação\"}", "{\"acao\":\"🚀\"}")) {
			int s = registrar(responsavelDeB, corpo);
			assertThat(s).as("corpo [" + corpo + "]").isBetween(400, 499);
		}
		assertThat(registrar(responsavelDeB, null)).isBetween(400, 499);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap14_cada_passo_vira_feito_pelos_fatos_e_o_cartao_some_com_os_quatro() {
		assertThat(passos(responsavelDeB)).isEqualTo("[" + passo("termo", "false") + "," + passo("conectar", "false") + "," + passo("base", "false") + ","
				+ passo("instrucoes", "false") + "," + passo("ia", "false") + "," + passo("teste", "false") + "]");
		aceitarOTermo(2);
		assertThat(passos(responsavelDeB)).contains(passo("termo", "true")).contains(passo("conectar", "false"));
		numeroDoCliente(2, 201, "atend-c2-1", "conectado");
		assertThat(passos(responsavelDeB)).contains(passo("conectar", "true"));
		assertThat(registrar(editorDeB, "{\"acao\":\"revisei\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).contains(passo("instrucoes", "true")).contains(passo("teste", "false")).contains(passo("base", "false"));
		// spec I, I4 (D7): "Serviços e preços" na base; só texto de verdade conta (o marcador do modelo, não)
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET ia_base = E'## Serviços e preços (a partir de)\n- [A ESCREVER: procedimento 1]' WHERE numero_id = 201");
		assertThat(passos(responsavelDeB)).contains(passo("base", "false"));
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET ia_base = E'## Serviços e preços\nLimpeza de pele: R$ 150' WHERE numero_id = 201");
		assertThat(passos(responsavelDeB)).contains(passo("base", "true")).as("U5 lote 2: com tudo, a IA responde no principal").contains(passo("ia", "true"));
		conversaComResposta(2, 291, 201, "55429999291@s.whatsapp.net", "2026-10-14T21:00:00", 2);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE mensagem SET wa_msg_id = 'w-b' WHERE conversa_id = 291 AND papel = 'assistant'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'w-b', 291, now())");
		assertThat(passos(responsavelDeB)).as("os seis feitos: o cartão some").isEqualTo("null");
	}

	@Test
	void cap14_um_passo_de_b_nunca_aparece_feito_por_causa_de_c_nem_de_a() {
		String deC = usuarioDoCliente(3, 390, "carla.c",
				Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_indicadores", "ver", "atendimento_exclusao", "editar"));
		aceitarOTermo(3);
		numeroDoCliente(3, 301, "atend-c3-1", "conectado");
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		aceitarOTermo(1);
		assertThat(registrar(deC, "{\"acao\":\"revisei\"}")).isEqualTo(204);
		PostgresDeTeste.compartilhado().semearComoDono(3,
				"UPDATE atendimento_config SET ia_base = E'## Serviços e preços\nLimpeza de pele: R$ 150' WHERE numero_id = 301");
		conversaComResposta(3, 391, 301, "55429999391@s.whatsapp.net", "2026-10-14T21:00:00", 2);
		PostgresDeTeste.compartilhado().semearComoDono(3, "UPDATE mensagem SET wa_msg_id = 'w-c' WHERE conversa_id = 391 AND papel = 'assistant'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (301, 'w-c', 391, now())");
		assertThat(passos(deC)).as("C fez os quatro").isEqualTo("null");
		assertThat(passos(responsavelDeB)).as("B não fez nenhum").isEqualTo("[" + passo("termo", "false") + "," + passo("conectar", "false") + ","
				+ passo("base", "false") + "," + passo("instrucoes", "false") + "," + passo("ia", "false") + "," + passo("teste", "false") + "]");
		// C dispensa; B continua com o cartão
		assertThat(registrar(deC, "{\"acao\":\"dispensar\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).isNotEqualTo("null");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("0");
	}

	@Test
	void cap14_o_passo_do_teste_exige_resposta_da_ia_e_nao_qualquer_envio() {
		numeroDoCliente(2, 201, "atend-c2-1", "conectado");
		conversaComResposta(2, 291, 201, "55429999291@s.whatsapp.net", "2026-10-14T21:00:00", 2);
		// um envio de um humano (a mensagem do papel user): não é a conversa de teste da IA
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE mensagem SET wa_msg_id = 'w-h' WHERE conversa_id = 291 AND papel = 'user'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'w-h', 291, now())");
		assertThat(passos(responsavelDeB)).contains(passo("teste", "false"));
	}

	@Test
	void cap14_a_sessao_da_equipe_em_acesso_editar_dispensa_e_a_em_ver_nao_e_a_revisao_dela_nao_conta() {
		var ver = abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		assertThat(registrar(tokenDaResposta(ver), "{\"acao\":\"dispensar\"}")).isEqualTo(403);
		var editar = abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajudar a clinica a configurar");
		String token = tokenDaResposta(editar);
		assertThat(registrar(token, "{\"acao\":\"revisei\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).as("a equipe revisando não marca o passo do cliente").contains(passo("instrucoes", "false"));
		assertThat(registrar(token, "{\"acao\":\"dispensar\"}")).isEqualTo(204);
		assertThat(passos(responsavelDeB)).isEqualTo("null");
	}

	@Test
	void cap14_revisei_em_paralelo_deixa_uma_linha_so_e_nenhum_500() throws Exception {
		int n = 8;
		var largada = new CountDownLatch(1);
		var respostas = new ArrayList<java.util.concurrent.Future<Integer>>();
		try (var pool = Executors.newFixedThreadPool(n)) {
			for (int i = 0; i < n; i++) {
				boolean dispensar = i % 2 == 0;
				respostas.add(pool.submit(() -> {
					largada.await();
					return registrar(responsavelDeB, dispensar ? "{\"acao\":\"dispensar\"}" : "{\"acao\":\"revisei\"}");
				}));
			}
			largada.countDown();
			for (var f : respostas) {
				assertThat(f.get()).isEqualTo(204);
			}
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("1");
		assertThat(comoSuperusuario(
				"SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2 AND instrucoes_revisadas_em IS NOT NULL AND primeiros_passos_dispensados_em IS NOT NULL"))
				.isEqualTo("1");
	}

	@Test
	void cap14_a_resposta_204_nao_tem_corpo() {
		var r = pedirFora("POST", ROTA, editorDeB, "{\"acao\":\"revisei\"}");
		assertThat(status(r)).isEqualTo(204);
		assertThat(texto(r)).isEmpty();
	}

	@Test
	void cap14_get_e_outros_metodos_na_rota_nao_registram_nada() {
		for (String metodo : List.of("GET", "PUT", "DELETE", "PATCH")) {
			int s = status(pedirFora(metodo, ROTA, responsavelDeB, "{\"acao\":\"dispensar\"}"));
			assertThat(s).as(metodo).isIn(404, 405);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}
}
