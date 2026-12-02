package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG3.15 (spec AG3): um cliente não lê nem opera a agenda de outro. A pessoa do cliente 3, com a agenda ligada e todas as funções, chama cada rota com id de compromisso, bloqueio, serviço, recurso
 * ou conversa do cliente 2: 404 (ou 422 no corpo), sem efeito; a fotografia das tabelas da agenda do cliente 2 é a mesma antes e depois. A conversa de um número do mesmo cliente que não aponta
 * para a agenda também é 404 (CompromissosDaConversaTest).
 */
class AgendaCalendarioEntreClientesTest extends BaseDoCalendario {

	private static final List<String> TABELAS = List.of("agenda_compromisso", "agenda_ocupacao", "agenda_bloqueio", "agenda_evento", "agenda_servico",
			"agenda_recurso");

	private String fotografiaDeB() {
		var sb = new StringBuilder();
		for (String tabela : TABELAS) {
			sb.append(comoSuperusuario(
					"SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text), '[]'::jsonb)::text FROM " + tabela + " t WHERE tenant_id = 2"));
		}
		return sb.toString();
	}

	@Test
	void cag3_15_o_cliente_3_nao_le_nem_opera_nada_do_cliente_2_com_os_ids_dele() {
		long conversaDeB = conversa(JID_ANA, "Ana Souza");
		long compromissoDeB = marcar("2026-10-16T10:00", "Ana Teste").get("id").asLong();
		long bloqueioDeB = corpo(
				post(recepcao, "/bloqueios", "{\"recurso_id\":null,\"dia_inteiro\":true,\"de\":\"2026-10-20\",\"ate\":\"2026-10-20\",\"motivo\":\"B\"}"))
				.get("id").asLong();

		criarCliente(3, "Clinica Sintetica C", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(3,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (301, 'atend-c3-301', 'C', '5500000000301', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (301, 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())");
		var comandos = new java.util.ArrayList<String>();
		comandos.add(
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (390, 'resp.c', 'resp.c', 'x', false, now(), now())");
		for (var f : Map.of("agenda", "editar", "cliente_config", "editar", "atendimento_conversas", "editar", "atendimento_envio", "editar").entrySet()) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (390, '" + f.getKey() + "', '" + f.getValue() + "')");
		}
		PostgresDeTeste.compartilhado().semearComoDono(3, comandos.toArray(String[]::new));
		var liga = pedirFora("PUT", "/api/equipe/clientes/3/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(liga)).as(texto(liga)).isEqualTo(200);
		String deC = tokenDoUsuario(390);
		assertThat(status(get(deC, ""))).isEqualTo(200);
		assertThat(corpo(get(deC, "")).get("servicos")).as("o cliente 3 não vê os serviços do 2").isEmpty();
		var antes = fotografiaDeB();

		assertThat(corpo(get(deC, "/compromissos?de=2026-10-01&ate=2026-10-31"))).isEmpty();
		assertThat(corpo(get(deC, "/compromissos?de=2026-10-01&ate=2026-10-31&recurso_id=" + carla))).isEmpty();
		assertThat(corpo(get(deC, "/bloqueios?de=2026-10-01&ate=2026-10-31"))).isEmpty();
		assertThat(status(get(deC, "/compromissos?conversa_id=" + conversaDeB))).as("conversa de outro cliente").isEqualTo(404);
		assertThat(status(get(deC, "/horarios?servico_id=" + limpeza + "&data=2026-10-16"))).as("serviço de outro cliente").isEqualTo(404);
		for (String acao : List.of("mover", "cancelar", "aprovar", "confirmar", "atendido", "falta")) {
			var corpo = acao.equals("mover") ? "{\"inicio\":\"2026-10-19T10:00\",\"encaixe\":false}" : acao.equals("cancelar") ? "{\"avisar_contato\":true}"
					: "{}";
			assertThat(status(post(deC, "/compromissos/" + compromissoDeB + "/" + acao, corpo))).as(acao + " com id de outro cliente").isEqualTo(404);
		}
		assertThat(status(pedirFora("DELETE", B + "/bloqueios/" + bloqueioDeB, deC, null))).as("bloqueio de outro cliente").isEqualTo(404);
		assertThat(status(post(deC, "/compromissos", corpoDeMarcar(limpeza, "2026-10-16T10:00", "Invasor")))).as("serviço de outro cliente ao marcar")
				.isEqualTo(404);
		var recursoDeB = post(deC, "/compromissos",
				"{\"servico_id\":null,\"titulo\":\"X\",\"duracao_min\":30,\"inicio\":\"2026-10-16T10:00\",\"recursos\":{\"profissional\":" + carla
						+ "},\"contato\":{\"nome\":\"Invasor\"},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(recursoDeB)).as("recurso de outro cliente").isEqualTo(422);
		var conversaAlheia = post(deC, "/compromissos",
				"{\"servico_id\":null,\"titulo\":\"X\",\"duracao_min\":30,\"inicio\":\"2026-10-16T10:00\",\"recursos\":{},\"contato\":{\"conversa_id\":"
						+ conversaDeB + ",\"nome\":\"Invasor\"},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(conversaAlheia)).as("conversa de outro cliente ao marcar").isEqualTo(422);
		assertThat(status(
				post(deC, "/bloqueios", "{\"recurso_id\":" + carla + ",\"dia_inteiro\":true,\"de\":\"2026-10-20\",\"ate\":\"2026-10-20\",\"motivo\":\"\"}")))
				.isEqualTo(422);
		assertThat(status(post(deC, "/bloqueios/previa",
				"{\"recurso_id\":" + carla + ",\"dia_inteiro\":true,\"de\":\"2026-10-20\",\"ate\":\"2026-10-20\",\"motivo\":\"\"}"))).isEqualTo(422);
		assertThat(evo.chamadas("sendtext")).as("nenhuma mensagem saiu").isEmpty();

		assertThat(fotografiaDeB()).as("nada do cliente 2 mudou").isEqualTo(antes);
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_compromisso WHERE tenant_id = 3")).as("e o cliente 3 não ganhou nada").isEqualTo("0");
		assertThat(compromissoDeB).isPositive();
	}
}
