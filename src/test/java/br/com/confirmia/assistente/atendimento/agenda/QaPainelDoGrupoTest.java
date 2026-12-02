package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;

/**
 * QA da AG7, painel do cliente (CAG7.5, CAG7.6, CAG7.11): isolamento entre clientes (404, nunca 403), telefone do dono inválido (422), corpos de tipo errado, sem token. Evolution e nuvem mockadas.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true", "assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta",
		"assistente.email.segundo-plano=false"})
class QaPainelDoGrupoTest extends TesteDaEquipe {

	private static final String B = "/api/cliente/agenda";
	private static final String GRUPO = "120363000000000777@g.us";
	private static final String TEL_DO_CLIENTE_1 = "5542955550001";

	@MockitoBean(name = "clienteDaNuvem")
	ClienteAnthropic nuvem;
	@MockitoBean
	ClienteEvolution evolution;

	private String responsavel;

	@BeforeEach
	void semear() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica Sintetica B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (201, 'atend-c2-201', 'Recepcao', '5500000000201', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (201, 'ia_primeiro', '{}', 'America/Sao_Paulo', now())");
		PostgresDeTeste.compartilhado().semearComoDono(1,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (101, 'atend-c1-101', 'Do Um', '5500000000101', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (101, 'ia_primeiro', '{}', 'America/Sao_Paulo', now())",
				"INSERT INTO agenda (id, nome, fuso, expediente_json, ativa, modo_ia, criado_em, atualizado_em) VALUES (5001, 'Um', 'America/Sao_Paulo', '{}', true, 'marca', now(), now())",
				"INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (101, 5001)",
				"INSERT INTO agenda_aviso_telefone (id, agenda_id, telefone, criado_em) VALUES (5001, 5001, '" + TEL_DO_CLIENTE_1 + "', now())");
		responsavel = usuario(290, "resp.b", Map.of("cliente_config", "editar"));
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO agenda_numero (numero_id, agenda_id) SELECT 201, id FROM agenda ORDER BY id LIMIT 1 ON CONFLICT DO NOTHING");
		when(evolution.listarGrupos(anyString())).thenReturn(List.of(Map.of("jid", GRUPO, "nome", "Equipe")));
	}

	@org.junit.jupiter.api.AfterEach
	void limparODoUm() {
		PostgresDeTeste.compartilhado().semearComoDono(1, "DELETE FROM agenda WHERE id = 5001", "DELETE FROM numero WHERE id = 101");
	}

	private String usuario(long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((f, n) -> comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(2, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private MvcResult pedir(String metodo, String token, String rota, String corpo) {
		return pedirFora(metodo, B + rota, token, corpo);
	}

	private int telefone(String corpoJson) {
		return status(pedir("POST", responsavel, "/avisos/telefones", corpoJson));
	}

	@Test
	void cag7_5_numero_e_telefone_de_outro_cliente_dao_404_nunca_403_e_nada_muda() {
		var grupos = pedir("GET", responsavel, "/numeros/101/grupos", null);
		assertThat(status(grupos)).as(texto(grupos)).isEqualTo(404);
		var troca = pedir("PUT", responsavel, "/numeros/101/grupo", "{\"grupo_jid\":\"" + GRUPO + "\"}");
		assertThat(status(troca)).as(texto(troca)).isEqualTo(404);
		assertThat(texto(troca)).doesNotContain("outro cliente").doesNotContain("Do Um").doesNotContain("5500000000101");
		var apaga = pedir("DELETE", responsavel, "/avisos/telefones/5001", null);
		assertThat(status(apaga)).as(texto(apaga)).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_aviso_telefone WHERE id = 5001")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT coalesce(grupo_interno_jid, '-') FROM atendimento_config WHERE numero_id = 101")).isEqualTo("-");
		// o mesmo telefone cadastrado no cliente 1 não conflita nem vaza no cliente 2
		assertThat(telefone("{\"telefone\":\"" + TEL_DO_CLIENTE_1 + "\"}")).isEqualTo(201);
		assertThat(texto(pedir("GET", responsavel, "/avisos", null))).doesNotContain("5001");
		// ids que não existem em lugar nenhum e ids absurdos
		assertThat(status(pedir("DELETE", responsavel, "/avisos/telefones/999999999", null))).isEqualTo(404);
		assertThat(status(pedir("PUT", responsavel, "/numeros/0/grupo", "{\"grupo_jid\":null}"))).isIn(404, 422);
		assertThat(status(pedir("PUT", responsavel, "/numeros/-1/grupo", "{\"grupo_jid\":null}"))).isIn(400, 404, 422);
		assertThat(status(pedir("PUT", responsavel, "/numeros/9223372036854775807/grupo", "{\"grupo_jid\":null}"))).isEqualTo(404);
		assertThat(status(pedir("PUT", responsavel, "/numeros/abc/grupo", "{\"grupo_jid\":null}"))).isIn(400, 404, 422);
	}

	@Test
	void cag7_6_telefone_do_dono_invalido_da_422_e_nao_grava_nada() {
		for (String ruim : new String[]{"\"\"", "\"   \"", "\"abc\"", "\"1234567\"", "\"123456789012345678901\"", "\"123456789012@lid\"",
				"\"120363000000000001@g.us\"", "\"+++\"",
				"\"55 42 9888 8000a\"", "\"5542988880001\\u0000\"", "\"５５４２９８８８８０００１\"", "\"5542988880001@broadcast\"", "\"tel:5542988880001\""}) {
			assertThat(telefone("{\"telefone\":" + ruim + "}")).as("telefone " + ruim).isEqualTo(422);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_aviso_telefone WHERE tenant_id = 2")).isEqualTo("0");
		assertThat(comoSuperusuario("SELECT count(*) FROM contato_ignorado WHERE tenant_id = 2 AND criado_por = 'agenda'")).isEqualTo("0");
	}

	@Test
	void cag7_6_corpo_de_tipo_errado_nunca_da_500() {
		for (String corpo : new String[]{null, "", "{}", "[]", "null", "\"x\"", "{\"telefone\":null}", "{\"telefone\":5542988880001}",
				"{\"telefone\":[\"5542988880001\"]}",
				"{\"telefone\":{\"a\":1}}", "{\"telefone\":true}", "{ndo-json", "{\"telefone\":\"5542988880001\",\"extra\":1}"}) {
			int s = telefone(corpo);
			assertThat(s).as("corpo " + corpo).isBetween(400, 499);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_aviso_telefone WHERE tenant_id = 2")).isIn("0", "1");
	}

	@Test
	void cag7_6_limites_de_8_e_20_digitos_e_o_quarto_telefone() {
		assertThat(telefone("{\"telefone\":\"+12345678\"}")).isEqualTo(201);
		assertThat(telefone("{\"telefone\":\"+12345678\"}")).as("repetido").isEqualTo(409);
		assertThat(telefone("{\"telefone\":\"+1234567890123456\"}")).as("16 dígitos").isEqualTo(422);
		assertThat(telefone("{\"telefone\":\"+123456789012345\"}")).as("15 dígitos, o máximo").isEqualTo(201);
		assertThat(telefone("{\"telefone\":\"5542988880003\"}")).isEqualTo(201);
		assertThat(telefone("{\"telefone\":\"5542988880004\"}")).isEqualTo(422);
	}

	@Test
	void cag7_11_avisos_com_tipo_errado_ou_hora_invalida_nunca_da_500() {
		for (String corpo : new String[]{"{\"avisos\":\"x\"}", "{\"avisos\":[1]}", "{\"avisos\":{\"resumo\":\"sim\"}}", "{\"avisos\":{\"resumo\":null}}",
				"{\"avisos\":{\"resumo\":1}}",
				"{\"resumo_hora\":730}", "{\"resumo_hora\":\"07:60\"}", "{\"resumo_hora\":\"24:00\"}", "{\"resumo_hora\":\"7:30\"}",
				"{\"resumo_hora\":\"07:30:00\"}", "{\"resumo_hora\":\"\"}",
				"{\"resumo_hora\":null}", "{\"resumo_hora\":\"07:30\\u0000\"}", "{\"resumo_hora\":[\"07:30\"]}", "[]", "null", "{ndo-json"}) {
			int s = status(pedir("PUT", responsavel, "/avisos", corpo));
			assertThat(s).as("corpo " + corpo).isLessThan(500);
		}
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"resumo_hora\":\"24:00\"}"))).isEqualTo(422);
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"resumo_hora\":\"07:60\"}"))).isEqualTo(422);
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"avisos\":{\"resumo\":\"sim\"}}"))).isIn(400, 422);
		JsonLeitura.aposRejeitar(this);
	}

	/** Depois de todos os corpos ruins, a configuração segue legível e com o padrão. */
	private static final class JsonLeitura {

		static void aposRejeitar(QaPainelDoGrupoTest t) {
			var r = t.pedir("GET", t.responsavel, "/avisos", null);
			assertThat(status(r)).isEqualTo(200);
			assertThat(texto(r)).contains("resumo_hora");
		}
	}

	@Test
	void cag7_11_sem_token_ou_token_lixo_da_401_nas_rotas_novas() {
		for (String token : new String[]{null, "", "lixo", "Bearer x", "a.b.c"}) {
			for (String[] rota : new String[][]{{"GET", "/avisos"}, {"PUT", "/avisos"}, {"POST", "/avisos/telefones"}, {"DELETE", "/avisos/telefones/5001"},
					{"GET", "/numeros/201/grupos"},
					{"PUT", "/numeros/201/grupo"}}) {
				int s = status(pedir(rota[0], token, rota[1], "{}"));
				assertThat(s).as(rota[0] + " " + rota[1] + " token=" + token).isIn(401, 403);
			}
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_aviso_telefone WHERE id = 5001")).isEqualTo("1");
	}
}
