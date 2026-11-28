package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * A ficha do cliente (spec Suporte, S2; CAS.8 e CAS.19): conta, assinatura, fotografia, avisos, acessos e suporte do cliente pedido, e nada de outro cliente. Cada cliente
 * tem sentinelas próprias em todas as tabelas da camada; a ficha de A nunca leva as de B, e o usuário do painel de um cliente recebe 403.
 */
class FichaDoClienteTest extends BaseDoSuporte {

	private static final List<String> DE_A = List.of("SENTINELA-A-RAZAO", "SENTINELA-A-DOC", "SENTINELA-A-MOTIVO", "SENTINELA-A-ATENDIMENTO");
	private static final List<String> DE_B = List.of("SENTINELA-B-RAZAO", "SENTINELA-B-DOC", "SENTINELA-B-MOTIVO", "SENTINELA-B-ATENDIMENTO",
			"SENTINELA-B-PLANO");

	@Autowired
	private FotografiaDosClientes fotografia;
	private long membro;

	@BeforeEach
	void semearACamada() {
		membro = criarMembro("membro.da.equipe");
		naCamada(
				"INSERT INTO equipe.plano (id, codigo, nome, preco_mensal_centavos) VALUES (1, 'basico', 'Basico', 29700), (2, 'sentinela-b', 'SENTINELA-B-PLANO', 1)",
				"INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em) VALUES (" + A
						+ ", 'SENTINELA-A-RAZAO', 'SENTINELA-A-DOC', 'a@clinica-a.test', '2026-09-01T10:00:00', now()), (" + B
						+ ", 'SENTINELA-B-RAZAO', 'SENTINELA-B-DOC', 'b@clinica-b.test', '2026-09-02T10:00:00', now())",
				"INSERT INTO equipe.assinatura (id, cliente_id, plano_id, periodicidade, estado, criado_em, atualizado_em) VALUES (1, " + A
						+ ", 1, 'mensal', 'ativa', '2026-09-01T10:00:00', now()), (2, " + B + ", 2, 'anual', 'suspensa', '2026-09-02T10:00:00', now())",
				"INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, pago_em, criado_em) VALUES (1, " + A
						+ ", 29700, 'pix', 'pago', '2026-10-05', '2026-10-04T09:00:00', now()), (1, " + A
						+ ", 29700, 'pix', 'pendente', '2026-11-05', NULL, now()), (2, " + B
						+ ", 1, 'boleto', 'atrasado', '2026-10-05', NULL, now())",
				"INSERT INTO equipe.acesso (membro_id, cliente_id, modo, motivo, aberto_em, expira_em, encerrado_em) VALUES (" + membro + ", " + A
						+ ", 'editar', 'SENTINELA-A-MOTIVO', '2026-10-10T10:00:00', '2026-10-10T11:00:00', '2026-10-10T10:30:00'), (" + membro + ", " + B
						+ ", 'editar', 'SENTINELA-B-MOTIVO', '2026-10-11T10:00:00', '2026-10-11T11:00:00', NULL)",
				"INSERT INTO equipe.atendimento_de_suporte (cliente_id, membro_id, em, canal, minutos, resumo, criado_em) VALUES (" + A + ", " + membro
						+ ", '2026-10-14T09:00:00', 'whatsapp', 20, 'SENTINELA-A-ATENDIMENTO', now()), (" + B + ", " + membro
						+ ", '2026-10-14T09:00:00', 'ligacao', 45, 'SENTINELA-B-ATENDIMENTO', now())");
		semear(A,
				"INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('custo_ia_mes', '2026-10', 80, 16, 20, '2026-10-10T10:00:00')");
		semear(B,
				"INSERT INTO aviso_de_limite (tipo, periodo, limiar, valor, limite, criado_em) VALUES ('custo_ia_mes', '2026-10', 80, 16, 20, '2026-10-11T10:00:00'), "
						+ "('custo_ia_mes', '2026-10', 100, 20, 20, '2026-10-12T10:00:00')");
		numero(A, 11, "conectado", "2026-10-15T14:00:00");
		limiteDeCusto(A, "20");
		custoDeIa(A, "17", "2026-10-03T10:00:00");
		ForaDoContexto.chamar(fotografia::voltar);
	}

	private JsonNode ficha(long cliente) {
		var resposta = obterFora(LISTA + "/" + cliente, tokenDoDonoDaEquipe());
		assertThat(status(resposta)).isEqualTo(200);
		return corpo(resposta);
	}

	@Test
	void cas8_a_ficha_de_a_traz_conta_assinatura_resumo_avisos_acessos_e_suporte() {
		JsonNode ficha = ficha(A);
		assertThat(ficha.get("cliente").get("id").asLong()).isEqualTo(A);
		assertThat(ficha.get("cliente").get("situacao").asString()).isEqualTo("ativo");
		assertThat(ficha.get("cliente").get("criado_em").asString()).isEqualTo("2026-09-01T10:00:00");
		assertThat(ficha.get("conta").get("razao_social").asString()).isEqualTo("SENTINELA-A-RAZAO");
		assertThat(ficha.get("conta").get("documento").asString()).isEqualTo("SENTINELA-A-DOC");
		assertThat(ficha.get("conta").get("email_cobranca").asString()).isEqualTo("a@clinica-a.test");
		assertThat(ficha.get("assinatura").get("estado").asString()).isEqualTo("ativa");
		assertThat(ficha.get("assinatura").get("plano").asString()).isEqualTo("basico");
		assertThat(ficha.get("assinatura").get("cortesia").asBoolean()).isFalse();
		assertThat(ficha.get("assinatura").get("cobrancas").size()).isEqualTo(2);
		assertThat(ficha.get("assinatura").get("cobrancas").get(0).get("estado").asString()).as("a mais recente primeiro").isEqualTo("pendente");
		assertThat(ficha.get("resumo").get("numeros_total").asInt()).isEqualTo(1);
		assertThat(ficha.get("resumo").get("custo_ia_percentual").asInt()).isEqualTo(85);
		assertThat(ficha.get("resumo").get("limite_custo_ia_usd").asDouble()).isEqualTo(20.0);
		assertThat(ficha.get("avisos").get("custo_ia_mes").get("total").asInt()).isEqualTo(1);
		assertThat(ficha.get("avisos").get("custo_ia_mes").get("ultimo_em").asString()).isEqualTo("2026-10-10T10:00:00");
		assertThat(ficha.get("acessos").size()).isEqualTo(1);
		assertThat(ficha.get("acessos").get(0).get("modo").asString()).isEqualTo("editar");
		assertThat(ficha.get("acessos").get(0).get("motivo").asString()).isEqualTo("SENTINELA-A-MOTIVO");
		assertThat(ficha.get("acessos").get(0).get("membro").asString()).isEqualTo("membro.da.equipe");
		assertThat(ficha.get("suporte").get("minutos_mes").asInt()).isEqualTo(20);
		assertThat(ficha.get("suporte").get("ultimos").size()).isEqualTo(1);
		assertThat(ficha.get("suporte").get("ultimos").get(0).get("canal").asString()).isEqualTo("whatsapp");
	}

	@Test
	void cas8_e_cas19_a_ficha_de_a_nao_leva_nada_de_b_e_a_de_b_nao_leva_nada_de_a() {
		String deA = ficha(A).toString();
		for (String sentinela : DE_B) {
			assertThat(deA).as("ficha de A").doesNotContain(sentinela);
		}
		assertThat(deA).contains("SENTINELA-A-RAZAO");
		String deB = ficha(B).toString();
		for (String sentinela : DE_A) {
			assertThat(deB).as("ficha de B").doesNotContain(sentinela);
		}
		assertThat(deB).contains("SENTINELA-B-RAZAO", "SENTINELA-B-PLANO");
		assertThat(ficha(B).get("avisos").get("custo_ia_mes").get("total").asInt()).isEqualTo(2);
	}

	@Test
	void cas8_sem_assinatura_e_sem_conta_os_blocos_vem_nulos_e_sem_fotografia_o_resumo_e_nulo() {
		criarCliente(3, "Clinica Sem Nada", "pendente");
		JsonNode ficha = ficha(3);
		assertThat(ficha.get("conta").isNull()).isTrue();
		assertThat(ficha.get("assinatura").isNull()).isTrue();
		assertThat(ficha.get("resumo").isNull()).isTrue();
		assertThat(ficha.get("avisos").size()).isZero();
		assertThat(ficha.get("acessos").size()).isZero();
		assertThat(ficha.get("suporte").get("minutos_mes").asInt()).isZero();
		assertThat(ficha.get("cliente").get("criado_em").isNull()).isTrue();
	}

	@Test
	void cas8_cliente_que_nao_existe_da_404_e_id_invalido_da_422() {
		assertThat(status(obterFora(LISTA + "/9999", tokenDoDonoDaEquipe()))).isEqualTo(404);
		assertThat(status(obterFora(LISTA + "/abc", tokenDoDonoDaEquipe()))).isEqualTo(422);
		assertThat(status(obterFora(LISTA + "/0", tokenDoDonoDaEquipe()))).isEqualTo(422);
	}

	@Test
	void cas8_a_ficha_nao_e_acesso_ao_cliente_e_nao_deixa_linha_na_auditoria_dele() {
		long antesA = Long.parseLong(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + A));
		ficha(A);
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + A))).isEqualTo(antesA);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE cliente_id = " + A)).as("nenhum acesso novo").isEqualTo("1");
	}

	@Test
	void cas5_o_usuario_do_painel_e_a_sessao_de_acesso_recebem_403_na_ficha_e_no_registro() {
		String deA = tokenDoUsuarioDeA();
		String corpo = "{\"canal\":\"whatsapp\",\"minutos\":5,\"resumo\":\"x\"}";
		String acessoDeEditar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), A, "editar", "conferir a pedido do cliente"));
		for (String token : List.of(deA, acessoDeEditar)) {
			var lida = obterFora(LISTA + "/" + A, token);
			assertThat(status(lida)).isEqualTo(403);
			assertThat(corpo(lida).get("detail").asString()).isEqualTo("master");
			var escrita = pedirFora("POST", LISTA + "/" + A + "/atendimentos", token, corpo);
			assertThat(status(escrita)).isEqualTo(403);
			assertThat(corpo(escrita).get("detail").asString()).isEqualTo("master");
		}
		// a sessão de acesso só para ver: a leitura é 403 master; a escrita já para na regra de somente leitura da F4, também 403 (nunca grava)
		String acessoDeVer = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), A, "ver", null));
		assertThat(corpo(obterFora(LISTA + "/" + A, acessoDeVer)).get("detail").asString()).isEqualTo("master");
		assertThat(status(pedirFora("POST", LISTA + "/" + A + "/atendimentos", acessoDeVer, corpo))).isEqualTo(403);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.atendimento_de_suporte WHERE resumo = 'x'")).isEqualTo("0");
	}

	@Test
	void cas19_a_camada_nunca_chega_a_um_usuario_do_cliente_em_nenhuma_rota_da_s() {
		String deB = usuarioDoCliente(B, USUARIO_DE_B, "bia.b", Map.of("atendimento_indicadores", "ver"));
		String painelB = texto(obterFora("/api/cliente/painel", deB)) + texto(obterFora("/api/eu", deB));
		for (String sentinela : DE_A) {
			assertThat(painelB).doesNotContain(sentinela);
		}
		for (String rota : List.of(LISTA, LISTA + "/" + A, LISTA + "/" + B)) {
			assertThat(status(obterFora(rota, deB))).as(rota).isEqualTo(403);
		}
	}
}
