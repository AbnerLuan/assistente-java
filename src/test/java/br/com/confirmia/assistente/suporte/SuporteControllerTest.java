package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * A lista de clientes da equipe (spec Suporte, S1; CAS.4, CAS.5 e CAS.6): a sessão da equipe sem acesso lê a fotografia na ordem de atenção, sem deixar rastro na auditoria
 * de nenhum cliente; o usuário do painel de um cliente e a sessão de acesso recebem 403 "master"; o corpo só leva contagens, estados e datas.
 */
class SuporteControllerTest extends BaseDoSuporte {

	private static final String SENTINELA_DO_CONTATO = "SENTINELA-NOME-DO-CONTATO";
	private static final String SENTINELA_DO_TEXTO = "SENTINELA-TEXTO-DA-CONVERSA";
	private static final String SENTINELA_DO_JID = "5599888877776@s.whatsapp.net";
	private static final String SENTINELA_DO_TELEFONE = "5599888877775";

	@Autowired
	private FotografiaDosClientes fotografia;

	@BeforeEach
	void semearAeB() {
		semear(A,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (11, 'inst-11', 'Recepcao', '"
						+ SENTINELA_DO_TELEFONE
						+ "', 'desconectado', '2026-10-15T13:50:00', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (21, 11, '" + SENTINELA_DO_JID + "', '" + SENTINELA_DO_CONTATO
						+ "', 'individual', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (21, '" + SENTINELA_DO_JID + "', 'user', '" + SENTINELA_DO_TEXTO
						+ "', '2026-10-15T13:00:00')");
		limiteDeCusto(A, "20");
		custoDeIa(A, "17", "2026-10-03T10:00:00");
	}

	private long auditorias(long cliente) {
		return Long.parseLong(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + cliente));
	}

	@Test
	void cas4_a_equipe_recebe_a_antes_de_b_com_o_atualizado_ha_e_sem_linha_nova_na_auditoria() {
		ForaDoContexto.chamar(fotografia::voltar);
		long antesA = auditorias(A);
		long antesB = auditorias(B);
		relogio.avancar(java.time.Duration.ofSeconds(90));
		var resposta = obterFora(LISTA, tokenDoDonoDaEquipe());
		assertThat(status(resposta)).isEqualTo(200);
		JsonNode itens = corpo(resposta);
		assertThat(itens.size()).isEqualTo(2);
		assertThat(itens.get(0).get("id").asLong()).as("A tem número desconectado há mais de 30 min e custo a 85%").isEqualTo(A);
		assertThat(itens.get(1).get("id").asLong()).isEqualTo(B);
		assertThat(itens.get(0).get("atencao")).extracting(JsonNode::asString).containsExactly("numero_desconectado", "custo_80");
		assertThat(itens.get(1).get("atencao").size()).isZero();
		assertThat(itens.get(0).get("atualizado_ha_s").asLong()).isEqualTo(90);
		assertThat(itens.get(0).get("numeros_total").asInt()).isEqualTo(1);
		assertThat(itens.get(0).get("custo_ia_percentual").asInt()).isEqualTo(85);
		assertThat(auditorias(A)).isEqualTo(antesA);
		assertThat(auditorias(B)).isEqualTo(antesB);
	}

	@Test
	void cas4_antes_da_primeira_fotografia_os_clientes_aparecem_sem_numeros() {
		JsonNode itens = corpo(obterFora(LISTA, tokenDoDonoDaEquipe()));
		assertThat(itens.size()).isEqualTo(2);
		assertThat(itens.get(0).get("calculado_em").isNull()).isTrue();
		assertThat(itens.get(0).get("atualizado_ha_s").isNull()).isTrue();
		assertThat(itens.get(0).get("nome").asString()).isNotBlank();
	}

	@Test
	void cas4_o_numero_desconectado_ha_menos_de_30_minutos_ainda_nao_pede_atencao() {
		semear(A, "UPDATE numero SET status_em = '2026-10-15T14:10:00' WHERE id = 11", "DELETE FROM uso");
		ForaDoContexto.chamar(fotografia::voltar);
		JsonNode itens = corpo(obterFora(LISTA, tokenDoDonoDaEquipe()));
		var a = itemDe(itens, A);
		assertThat(a.get("atencao").size()).as("sem custo e com o número desconectado há 20 min").isZero();
		assertThat(itens.get(0).get("nome").asString()).as("sem atenção, a ordem é por nome")
				.isEqualTo(a.get("nome").asString().compareToIgnoreCase(itemDe(itens, B).get("nome").asString()) < 0 ? a.get("nome").asString()
						: itemDe(itens, B).get("nome").asString());
	}

	@Test
	void cas4_o_filtro_de_situacao_e_o_valor_invalido_da_422() {
		criarCliente(3, "Clinica Suspensa", "suspenso");
		ForaDoContexto.chamar(fotografia::voltar);
		JsonNode suspensos = corpo(obterFora(LISTA + "?situacao=suspenso", tokenDoDonoDaEquipe()));
		assertThat(suspensos.size()).isEqualTo(1);
		assertThat(suspensos.get(0).get("id").asLong()).isEqualTo(3);
		assertThat(status(obterFora(LISTA + "?situacao=qualquer", tokenDoDonoDaEquipe()))).isEqualTo(422);
	}

	@Test
	void cas4_um_cliente_suspenso_tambem_e_fotografado() {
		criarCliente(3, "Clinica Suspensa", "suspenso");
		ForaDoContexto.chamar(fotografia::voltar);
		assertThat(resumo(3, "situacao")).isEqualTo("suspenso");
	}

	@Test
	void cas5_o_usuario_do_painel_de_um_cliente_e_a_sessao_de_acesso_recebem_403_master() {
		String deA = tokenDoUsuarioDeA();
		String deB = usuarioDoCliente(B, USUARIO_DE_B, "bia.b", java.util.Map.of("atendimento_indicadores", "ver"));
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), A, "ver", null));
		for (String token : List.of(deA, deB, acesso)) {
			var resposta = obterFora(LISTA, token);
			assertThat(status(resposta)).isEqualTo(403);
			assertThat(corpo(resposta).get("detail").asString()).isEqualTo("master");
		}
		assertThat(status(obterFora(LISTA, null))).as("sem token, 401").isEqualTo(401);
	}

	@Test
	void cas6_o_corpo_nao_leva_jid_telefone_nome_de_contato_nem_texto_de_mensagem() {
		ForaDoContexto.chamar(fotografia::voltar);
		String corpo = texto(obterFora(LISTA, tokenDoDonoDaEquipe()));
		assertThat(corpo).doesNotContain(SENTINELA_DO_CONTATO, SENTINELA_DO_TEXTO, SENTINELA_DO_JID, SENTINELA_DO_TELEFONE, "5599888877", "s.whatsapp.net");
		assertThat(corpo).contains("\"ultima_recebida_em\":\"2026-10-15T13:00:00\"");
	}

	private static JsonNode itemDe(JsonNode itens, long id) {
		var achados = new ArrayList<JsonNode>();
		itens.forEach(i -> {
			if (i.get("id").asLong() == id) {
				achados.add(i);
			}
		});
		return achados.getFirst();
	}
}
