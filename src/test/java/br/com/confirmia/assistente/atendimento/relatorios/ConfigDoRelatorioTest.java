package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAR.13 (spec R, R3, D8): {@code PUT /api/cliente/relatorios/config} só com inteiro de 1 ao teto (0, negativo, texto, decimal e acima do teto dão 422 no formato
 * {@code {"detail": [...]}}), "Recepção" recebe 403, o cliente pendente 403 {@code cliente_pendente}, a instalação 404, a equipe em {@code editar} grava (auditado) e em
 * {@code ver} não; o valor de um cliente não aparece no outro.
 */
@TestPropertySource(properties = {"assistente.relatorios.conta-em-reais.ativo=true"})
class ConfigDoRelatorioTest extends BaseDosRelatorios {

	private static final String ROTA = "/api/cliente/relatorios/config";
	private String gestaoB;
	private String recepcaoB;

	@BeforeEach
	void cenario() {
		gestaoB = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		recepcaoB = usuarioDoCliente(2, USUARIO_RECEPCAO_B, "recepcao.b", recepcao());
	}

	private static String corpoDe(String valor) {
		return "{\"valor_medio_centavos\":" + valor + "}";
	}

	@Test
	void car13_valor_invalido_da_422_com_detail_em_lista_e_nada_grava() {
		for (String ruim : new String[]{"0", "-1", "\"350\"", "350.0", "350.5", "10000001", "true", "null", "99999999999999999999"}) {
			var r = pedirFora("PUT", ROTA, gestaoB, corpoDe(ruim));
			assertThat(status(r)).as(ruim).isEqualTo(422);
			assertThat(corpo(r).get("detail").isArray()).as(ruim).isTrue();
		}
		assertThat(status(pedirFora("PUT", ROTA, gestaoB, "{}"))).as("sem o campo").isEqualTo(422);
		assertThat(status(pedirFora("PUT", ROTA, gestaoB, "{\"valor_medio_centavos\":100,\"outro\":1}"))).as("campo a mais").isEqualTo(422);
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_config")).isEqualTo("0");
	}

	@Test
	void car13_nos_limites_grava_e_o_valor_valido_volta_no_get() {
		for (String bom : new String[]{"1", "10000000", "35000"}) {
			var r = pedirFora("PUT", ROTA, gestaoB, corpoDe(bom));
			assertThat(status(r)).as(bom).isEqualTo(200);
			assertThat(corpo(r).get("valor_medio_centavos").asLong()).isEqualTo(Long.parseLong(bom));
			assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
		}
		assertThat(corpo(obterFora(ROTA, gestaoB)).get("valor_medio_centavos").asLong()).isEqualTo(35000);
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_config WHERE tenant_id = 2")).as("uma linha só, trocada").isEqualTo("1");
		assertThat(comoSuperusuario("SELECT atualizado_por FROM relatorio_config WHERE tenant_id = 2")).isEqualTo("usuario:" + USUARIO_GESTAO_B);
	}

	@Test
	void car13_recepcao_recebe_403_no_get_e_no_put() {
		assertThat(status(obterFora(ROTA, recepcaoB))).isEqualTo(403);
		assertThat(status(pedirFora("PUT", ROTA, recepcaoB, corpoDe("35000")))).isEqualTo(403);
	}

	@Test
	void car13_o_valor_de_um_cliente_nao_aparece_no_outro() {
		pedirFora("PUT", ROTA, gestaoB, corpoDe("35000"));
		criarCliente(3, "Clinica Sintetica C", "ativo");
		String gestaoC = usuarioDoCliente(3, 390, "gestao.c", gestao());
		assertThat(corpo(obterFora(ROTA, gestaoC)).get("valor_medio_centavos").isNull()).isTrue();
	}

	@Test
	void cliente_pendente_recebe_403_cliente_pendente_no_put() {
		criarCliente(3, "Clinica Sintetica C", "pendente");
		String gestaoC = usuarioDoCliente(3, 390, "gestao.c", gestao());
		var r = pedirFora("PUT", ROTA, gestaoC, corpoDe("35000"));
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("cliente_pendente");
		assertThat(status(obterFora(ROTA, gestaoC))).isEqualTo(403);
	}

	@Test
	void a_instalacao_recebe_404() {
		String dono = tokenDoDono();
		assertThat(status(obterFora(ROTA, dono))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", ROTA, dono, corpoDe("35000")))).isEqualTo(404);
	}

	@Test
	void a_equipe_grava_em_editar_com_a_auditoria_e_em_ver_recebe_somente_leitura() {
		String emVer = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora(ROTA, emVer))).isEqualTo(200);
		var recusada = pedirFora("PUT", ROTA, emVer, corpoDe("35000"));
		assertThat(status(recusada)).isEqualTo(403);
		assertThat(corpo(recusada).get("detail").asString()).isEqualTo("somente_leitura");

		String emEditar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "valor médio da clínica"));
		assertThat(status(pedirFora("PUT", ROTA, emEditar, corpoDe("35000")))).isEqualTo(200);
		assertThat(comoSuperusuario("SELECT atualizado_por FROM relatorio_config WHERE tenant_id = 2")).startsWith("equipe:");
		assertThat(comoSuperusuario(
				"SELECT login FROM painel_auditoria WHERE tenant_id = 2 AND metodo = 'PUT' AND rota LIKE '%/relatorios/config%' ORDER BY id DESC LIMIT 1"))
				.startsWith("equipe:");
	}
}
