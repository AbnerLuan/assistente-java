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
		"assistente.agenda.ativo=true", "assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta",
		"assistente.email.segundo-plano=false"})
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

	@Test
	void cagd14_quem_configura_da_o_poder_de_comandar_e_liga_o_grupo_sem_prefixo() {
		JsonNode padrao = corpo(pedir("GET", responsavel, "/avisos", null));
		assertThat(padrao.get("grupo_sem_prefixo").asBoolean()).isFalse();
		var novo = pedir("POST", responsavel, "/avisos/telefones", "{\"telefone\":\"5542988880001\"}");
		assertThat(corpo(novo).get("opera").asBoolean()).as("cadastrar para receber avisos não dá poder").isFalse();
		long id = corpo(novo).get("id").asLong();
		var dado = pedir("PUT", responsavel, "/avisos/telefones/" + id, "{\"opera\":true}");
		assertThat(status(dado)).as(texto(dado)).isEqualTo(200);
		assertThat(corpo(dado).get("opera").asBoolean()).isTrue();
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"grupo_sem_prefixo\":true}"))).isEqualTo(200);
		JsonNode depois = corpo(pedir("GET", soVer, "/avisos", null));
		assertThat(depois.get("grupo_sem_prefixo").asBoolean()).isTrue();
		assertThat(depois.get("telefones").get(0).get("opera").asBoolean()).isTrue();

		assertThat(status(pedir("PUT", soVer, "/avisos/telefones/" + id, "{\"opera\":false}"))).isEqualTo(403);
		assertThat(status(pedir("PUT", recepcao, "/avisos/telefones/" + id, "{\"opera\":false}"))).isEqualTo(403);
		assertThat(status(pedir("PUT", soVer, "/avisos", "{\"grupo_sem_prefixo\":false}"))).isEqualTo(403);
		assertThat(status(pedir("PUT", responsavel, "/avisos/telefones/" + id, "{\"opera\":\"sim\"}"))).isEqualTo(422);
		assertThat(status(pedir("PUT", responsavel, "/avisos/telefones/" + id, "{}"))).isEqualTo(422);
		assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"grupo_sem_prefixo\":1}"))).isEqualTo(422);
		assertThat(status(pedir("PUT", responsavel, "/avisos/telefones/999999", "{\"opera\":true}"))).isEqualTo(404);
	}

	@Test
	void smoke_o_grupo_salvo_volta_pela_rota_do_grupo_e_so_o_proprio_numero_da_agenda_responde() {
		assertThat(corpo(pedir("GET", responsavel, "/numeros/201/grupo", null)).get("grupo_jid").isNull()).isTrue();
		assertThat(status(pedir("PUT", responsavel, "/numeros/201/grupo", "{\"grupo_jid\":\"" + GRUPO + "\"}"))).isEqualTo(200);
		var lido = corpo(pedir("GET", soVer, "/numeros/201/grupo", null));
		assertThat(lido.get("grupo_jid").asString()).isEqualTo(GRUPO);
		assertThat(lido.get("numero_id").asLong()).isEqualTo(201);
		assertThat(status(pedir("GET", responsavel, "/numeros/202/grupo", null))).as("número de fora da agenda").isEqualTo(404);
		assertThat(status(pedir("GET", recepcao, "/numeros/201/grupo", null))).isEqualTo(403);
	}

	@Test
	void smoke_falha_da_evolution_ao_listar_os_grupos_e_502_e_nunca_500() {
		when(evolution.listarGrupos(anyString())).thenThrow(new br.com.confirmia.assistente.numeros.evolution.ErroEvolution());
		var r = pedir("GET", responsavel, "/numeros/201/grupos", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(502);
		assertThat(texto(r)).doesNotContain("atend-c2-201");
	}

	@Test
	void smoke_grupo_sem_nome_vai_com_o_nome_vazio_e_nunca_com_o_jid() {
		when(evolution.listarGrupos(anyString()))
				.thenReturn(List.of(Map.of("jid", GRUPO, "nome", GRUPO), Map.of("jid", "120363000000000888@g.us", "nome", "Equipe")));
		var lista = corpo(pedir("GET", responsavel, "/numeros/201/grupos", null));
		assertThat(lista.get(0).get("nome").asString()).isEmpty();
		assertThat(lista.get(1).get("nome").asString()).isEqualTo("Equipe");
	}

	@Test
	void smoke_a_hora_do_resumo_precisa_estar_na_janela_de_envio_da_agenda() {
		for (String boa : List.of("06:00", "07:30", "19:59")) {
			assertThat(status(pedir("PUT", responsavel, "/avisos", "{\"resumo_hora\":\"" + boa + "\"}"))).as(boa).isEqualTo(200);
		}
		for (String ruim : List.of("05:59", "20:00", "23:30", "00:10")) {
			var r = pedir("PUT", responsavel, "/avisos", "{\"resumo_hora\":\"" + ruim + "\"}");
			assertThat(status(r)).as(ruim).isEqualTo(422);
			assertThat(texto(r)).contains("resumo_hora").contains("08:00").contains("20:00");
		}
		assertThat(corpo(pedir("GET", responsavel, "/avisos", null)).get("resumo_hora").asString()).isEqualTo("19:59");
	}
}
