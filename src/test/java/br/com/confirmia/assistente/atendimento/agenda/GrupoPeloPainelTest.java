package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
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
import tools.jackson.databind.JsonNode;

/** CAG7.6 e CAG7.11: o grupo da equipe, os avisos e os telefones do dono pelo painel do cliente (cliente 2, função agenda ligada), com a Evolution mockada. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true", "assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.email.segundo-plano=false"})
class GrupoPeloPainelTest extends TesteDaEquipe {

	private static final String B = "/api/cliente/agenda";
	private static final String GRUPO = "120363000000000777@g.us";

	@MockitoBean(name = "clienteDaNuvem")
	ClienteAnthropic nuvem;
	@MockitoBean
	ClienteEvolution evolution;

	private String responsavel;
	private String soVer;
	private String recepcao;

	@BeforeEach
	void semear() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica Sintetica B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (201, 'atend-c2-201', 'Recepcao', '5500000000201', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (201, 'ia_primeiro', '{}', 'America/Sao_Paulo', now())",
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (202, 'atend-c2-202', 'Fora', '5500000000202', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (202, 'ia_primeiro', '{}', 'America/Sao_Paulo', now())");
		responsavel = usuario(290, "resp.b", Map.of("cliente_config", "editar"));
		soVer = usuario(291, "ver.b", Map.of("cliente_config", "ver"));
		recepcao = usuario(292, "rec.b", Map.of("atendimento_conversas", "editar"));
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM agenda_numero WHERE numero_id = 202",
				"INSERT INTO agenda_numero (numero_id, agenda_id) SELECT 201, id FROM agenda ORDER BY id LIMIT 1 ON CONFLICT DO NOTHING");
		when(evolution.listarGrupos(anyString())).thenReturn(List.of(Map.of("jid", GRUPO, "nome", "Equipe")));
	}

	private String usuario(long id, String login, Map<String, String> funcoes) {
		var comandos = new java.util.ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '" + login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((f, n) -> comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(2, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private MvcResult pedir(String metodo, String token, String rota, String corpo) {
		return pedirFora(metodo, B + rota, token, corpo);
	}

	private String grupoGravado() {
		return comoSuperusuario("SELECT coalesce(grupo_interno_jid, '-') FROM atendimento_config WHERE numero_id = 201");
	}

	@Test
	void cag7_11_escolhe_o_grupo_da_lista_e_recusa_o_de_fora_e_o_numero_de_fora_da_agenda() {
		var lista = pedir("GET", responsavel, "/numeros/201/grupos", null);
		assertThat(status(lista)).as(texto(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains(GRUPO);
		assertThat(status(pedir("PUT", responsavel, "/numeros/201/grupo", "{\"grupo_jid\":\"" + GRUPO + "\"}"))).isEqualTo(200);
		assertThat(grupoGravado()).isEqualTo(GRUPO);
		assertThat(status(pedir("PUT", responsavel, "/numeros/201/grupo", "{\"grupo_jid\":\"999@g.us\"}"))).isEqualTo(422);
		assertThat(grupoGravado()).isEqualTo(GRUPO);
		assertThat(status(pedir("PUT", responsavel, "/numeros/201/grupo", "{\"grupo_jid\":null}"))).isEqualTo(200);
		assertThat(grupoGravado()).isEqualTo("-");
		assertThat(status(pedir("PUT", responsavel, "/numeros/202/grupo", "{\"grupo_jid\":\"" + GRUPO + "\"}"))).isEqualTo(404);
		assertThat(status(pedir("PUT", responsavel, "/numeros/201/grupo", "{\"x\":1}"))).isEqualTo(422);
	}

	@Test
	void cag7_11_permissoes_quem_so_ve_le_e_recepcao_nao_entra() {
		assertThat(status(pedir("GET", soVer, "/avisos", null))).isEqualTo(200);
		assertThat(status(pedir("PUT", soVer, "/avisos", "{\"resumo_hora\":\"08:00\"}"))).isEqualTo(403);
		assertThat(status(pedir("PUT", soVer, "/numeros/201/grupo", "{\"grupo_jid\":null}"))).isEqualTo(403);
		assertThat(status(pedir("GET", recepcao, "/avisos", null))).isEqualTo(403);
		assertThat(status(pedir("POST", recepcao, "/avisos/telefones", "{\"telefone\":\"5542988880001\"}"))).isEqualTo(403);
	}

	@Test
	void cag7_6_avisos_hora_e_telefones_do_dono_com_a_lista_de_ignorados() {
		JsonNode padrao = corpo(pedir("GET", responsavel, "/avisos", null));
		assertThat(padrao.get("resumo_hora").asString()).isEqualTo("07:30");
		assertThat(padrao.get("avisos").get("resumo").asBoolean()).isTrue();
		var gravado = pedir("PUT", responsavel, "/avisos", "{\"avisos\":{\"resumo\":false},\"resumo_hora\":\"08:15\"}");
		assertThat(status(gravado)).as(texto(gravado)).isEqualTo(200);
		assertThat(corpo(gravado).get("avisos").get("resumo").asBoolean()).isFalse();
		assertThat(corpo(gravado).get("resumo_hora").asString()).isEqualTo("08:15");
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"avisos\":{\"inventado\":true}}"))).isEqualTo(422);
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"resumo_hora\":\"25:99\"}"))).isEqualTo(422);

		var novo = pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"+55 (42) 98888-0001\"}");
		assertThat(status(novo)).as(texto(novo)).isEqualTo(201);
		long id = corpo(novo).get("id").asLong();
		assertThat(comoSuperusuario("SELECT count(*) FROM contato_ignorado WHERE numero_id = 201 AND criado_por = 'agenda'")).isEqualTo("1");
		assertThat(status(pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"5542988880001\"}"))).isEqualTo(409);
		assertThat(comoSuperusuario("SELECT criado_por FROM agenda_aviso_telefone WHERE id = " + id)).as("quem cadastrou").isEqualTo("290");
		assertThat(status(pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"123456789012@lid\"}"))).as("@lid não é telefone").isEqualTo(422);
		assertThat(status(pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"120363000000000001@g.us\"}"))).isEqualTo(422);
		for (int i = 2; i <= 3; i++) {
			assertThat(status(pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"554298888000" + i + "\"}"))).isEqualTo(201);
		}
		assertThat(status(pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"5542988880009\"}"))).isEqualTo(422);
		assertThat(status(pedir("DELETE", responsavel, "/avisos/telefones/" + id, null))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT count(*) FROM contato_ignorado WHERE numero_id = 201 AND criado_por = 'agenda'")).isEqualTo("2");
		assertThat(status(pedir("DELETE", responsavel, "/avisos/telefones/" + id, null))).isEqualTo(404);
	}
}
