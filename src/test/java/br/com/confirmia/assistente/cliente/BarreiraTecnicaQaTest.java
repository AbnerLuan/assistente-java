package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.FuncoesDoCliente;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA adversarial da barreira da D5 (CAP.3): a barreira não depende da chave (a chave fica DESLIGADA aqui), vale em toda rota do contrato cujo caminho fala de config, sombra, envio em
 * massa, integração, assistente ou logs (varredura do contrato, não do catálogo), cobre o corpo de gravação por {@code POST /api/usuarios} também, e não atrapalha a equipe em "ver como".
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=false")
class BarreiraTecnicaQaTest extends BaseDoPainelDoCliente {

	private static final List<String> PALAVRAS_TECNICAS = List.of("/config", "sugestoes", "/envios", "integracao", "/assistente", "/logs", "/comandos",
			"/modos", "/custos", "/grupos",
			"/retomada", "numeros/resumo");

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", todasAsFuncoes());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
	}

	@Test
	void cap3_com_a_chave_desligada_a_barreira_vale_do_mesmo_jeito_em_toda_rota_do_contrato_com_palavra_tecnica() throws Exception {
		var contrato = JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-atendimento.json")));
		var sem403 = new ArrayList<String>();
		int conferidas = 0;
		for (var caminho : contrato.get("paths").properties()) {
			// /api/conta/config (C2) é a leitura pública do que o cadastro oferece: não é rota técnica, só tem "config" no nome; a configuração da conversa (G3: apelido e IA responde) é do cliente, não é rota técnica
			if (PALAVRAS_TECNICAS.stream().noneMatch(caminho.getKey()::contains) || "/api/conta/config".equals(caminho.getKey())
					|| "/api/atendimento/conversas/{conversa_id}/configuracao".equals(caminho.getKey())) {
				continue;
			}
			for (String metodo : caminho.getValue().propertyNames()) {
				if (!List.of("get", "post", "put", "patch", "delete").contains(metodo)) {
					continue;
				}
				String url = caminho.getKey().replaceAll("[{][^}]*[}]", "201");
				var r = pedirFora(metodo.toUpperCase(), url, tokenDeB, metodo.equals("get") || metodo.equals("delete") ? null : "{}");
				conferidas++;
				if (status(r) != 403 && status(r) != 307 && !(status(r) == 404 && texto(r).equals("{\"detail\":\"Not Found\"}"))) {
					sem403.add(metodo.toUpperCase() + " " + caminho.getKey() + " -> " + status(r) + " " + texto(r));
				}
			}
		}
		assertThat(conferidas).isGreaterThan(20);
		assertThat(sem403).as("rotas técnicas que o usuário de B alcançou").isEmpty();
	}

	@Test
	void cap3_o_numero_de_b_nao_vaza_a_config_pela_rota_estreita_nem_pelo_resumo() {
		for (String url : new String[]{"/api/atendimento/numeros/201/config", "/api/atendimento/numeros/resumo", "/api/atendimento/numeros/201/custos",
				"/api/atendimento/numeros/201/retomada"}) {
			var r = obterFora(url, tokenDeB);
			assertThat(status(r)).as(url).isEqualTo(403);
			assertThat(texto(r)).as(url).doesNotContain("horario").doesNotContain("limite_diario_usd");
		}
	}

	@Test
	void cap3_gravar_funcao_tecnica_na_criacao_do_usuario_de_b_da_422_e_nao_cria_o_usuario() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "criar usuario a pedido"));
		String antes = comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2");
		for (String tecnica : FuncoesDoCliente.TECNICAS) {
			for (String nivel : new String[]{"ver", "editar"}) {
				var r = pedirFora("POST", "/api/usuarios", acesso,
						"{\"login\":\"novo." + tecnica + "@example.com\",\"nome\":\"Novo\",\"permissoes\":{\"atendimento_conversas\":\"ver\",\"" + tecnica
								+ "\":\"" + nivel + "\"}}");
				assertThat(status(r)).as(tecnica + "/" + nivel).isIn(422, 400);
			}
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2")).as("nenhum usuário nasceu").isEqualTo(antes);
		var ok = pedirFora("POST", "/api/usuarios", acesso,
				"{\"login\":\"recepcao@example.com\",\"nome\":\"Recepção ✨\",\"permissoes\":{\"atendimento_conversas\":\"editar\",\"atendimento_config\":\"nenhum\"}}");
		assertThat(status(ok)).as(texto(ok)).isEqualTo(201);
	}

	@Test
	void cap3_o_usuario_criado_na_instalacao_pode_ter_a_funcao_tecnica_e_ela_vale() {
		var r = pedirFora("POST", "/api/usuarios", tokenDoDonoDaEquipe(),
				"{\"login\":\"tecnica@example.com\",\"nome\":\"Tecnica\",\"permissoes\":{\"atendimento_config\":\"editar\"}}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("permissoes").get("atendimento_config").asString()).isEqualTo("editar");
	}

	@Test
	void cap3_a_funcao_tecnica_gravada_por_sql_para_b_continua_sem_valer_depois_de_mexer_em_outras() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajustar a grade a pedido"));
		var r = pedirFora("PUT", "/api/usuarios/" + USUARIO_DE_B, acesso, "{\"permissoes\":{\"atendimento_conversas\":\"editar\"}}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("permissoes").has("atendimento_config")).isFalse();
		// a linha técnica foi apagada ou continua gravada, mas nunca vale
		assertThat(status(obterFora("/api/atendimento/numeros/201/config", tokenDeB))).isIn(403, 401);
	}

	@Test
	void cap3_a_equipe_em_ver_como_alcanca_a_config_de_b_para_ler_e_so_o_modo_ver_barra_a_escrita() {
		String ver = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		var leitura = obterFora("/api/atendimento/numeros/201/config", ver);
		assertThat(status(leitura)).as(texto(leitura)).isEqualTo(200);
		var escrita = pedirFora("PUT", "/api/atendimento/numeros/201/config", ver, "{}");
		assertThat(status(escrita)).isEqualTo(403);
		assertThat(texto(escrita)).isEqualTo("{\"detail\":\"somente_leitura\"}");
		assertThat(status(obterFora("/api/atendimento/sugestoes", ver))).isEqualTo(200);
	}

	@Test
	void cap3_o_usuario_da_instalacao_com_a_chave_desligada_continua_com_tudo_o_que_tinha() {
		String tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", todasAsFuncoes());
		PostgresDeTeste.compartilhado().semearComoDono(1,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (101, 'atend-a1', 'A', '5500000000101', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (101, 'ia_primeiro', '{}', 'America/Sao_Paulo', now())");
		assertThat(status(obterFora("/api/atendimento/numeros/101/config", tokenDeA))).isEqualTo(200);
		assertThat(status(obterFora("/api/atendimento/sugestoes", tokenDeA))).isEqualTo(200);
		assertThat(status(obterFora("/api/atendimento/envios", tokenDeA))).isEqualTo(200);
		assertThat(status(obterFora("/api/logs", tokenDeA))).isEqualTo(200);
	}

	@Test
	void cap3_nenhuma_funcao_tecnica_aparece_nas_funcoes_do_eu_nem_com_o_nivel_maximo_gravado() {
		var eu = corpo(obterFora("/api/eu", tokenDeB)).get("permissoes");
		for (String tecnica : FuncoesDoCliente.TECNICAS) {
			assertThat(eu.has(tecnica)).as(tecnica).isFalse();
		}
		assertThat(CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")).containsAll(FuncoesDoCliente.TECNICAS);
	}
}
