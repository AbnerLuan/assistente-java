package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.config.Perfil;

/**
 * CA15.21 (spec 15, D13), perfil ATENDIMENTO: permissoes das 7 rotas. Indicadores = atendimento_indicadores ver; sugestoes e resumo =
 * atendimento_sombra ver; avaliacao = atendimento_sombra editar; custos = atendimento_config ver. O 403 e {"detail": "<funcao>"} e o dono
 * passa em tudo. Portes de test_spec14_indicadores.py::test_ca14_8_* e test_spec32_modos.py::test_ca32_7_so_indicadores_ve_o_modo...
 */
class PermissoesDosIndicadoresTest extends BaseDosIndicadores {

	static final String AUSENTE = "Token ausente: faça login em /api/auth/login";
	static final String INVALIDO = "Token inválido ou expirado";

	private Resp chamarRota(String metodo, String rota, String token) {
		String corpo = metodo.equals("POST") ? "{\"avaliacao\":\"boa\"}" : null;
		return http(metodo, API + rota, token, corpo);
	}

	/** As 7 rotas, com um pedido valido (o 200 do dono). */
	private List<String[]> rotas() {
		long c = conv(numA, J1);
		long p = ped(c, "2026-10-16T13:00:00").sombra().salvar();
		return List.of(new String[]{"GET", "/indicadores"}, new String[]{"GET", "/indicadores?so_saude=true"},
				new String[]{"GET", "/indicadores/sem-resposta"}, new String[]{"GET", "/indicadores.csv"},
				new String[]{"GET", "/sugestoes"}, new String[]{"GET", "/sugestoes/resumo"},
				new String[]{"POST", "/sugestoes/" + p + "/avaliacao"}, new String[]{"GET", "/numeros/" + numA + "/custos"});
	}

	// port: test_spec14_indicadores.py::test_ca14_8_catalogo_so_ver_e_so_atendimento
	@Test
	void ca15_21_catalogo_atendimento_indicadores_so_atendimento_so_ver_e_as_quatro_rotas() {
		var f = CatalogoDePermissoes.FUNCOES.get("atendimento_indicadores");
		assertThat(f.perfis()).containsExactly(Perfil.ATENDIMENTO);
		assertThat(f.niveis()).containsExactly("ver");
		assertThat(f.ver()).containsExactlyInAnyOrder(new CatalogoDePermissoes.Rota("GET", "/api/atendimento/indicadores"),
				new CatalogoDePermissoes.Rota("GET", "/api/atendimento/indicadores/sem-resposta"),
				new CatalogoDePermissoes.Rota("GET", "/api/atendimento/indicadores.csv"), new CatalogoDePermissoes.Rota("GET", "/api/cliente/inicio"),
				// Spec O, O4: os indicadores do painel do cliente
				new CatalogoDePermissoes.Rota("GET", "/api/cliente/indicadores"), new CatalogoDePermissoes.Rota("GET", "/api/cliente/indicadores.csv"),
				new CatalogoDePermissoes.Rota("GET", "/api/cliente/indicadores/por-atendente"),
				// Spec AG8: a seção Agenda dos indicadores do cliente
				new CatalogoDePermissoes.Rota("GET", "/api/cliente/indicadores/agenda"));
		assertThat(f.editar()).isEmpty();
	}

	@Test
	void ca15_21_catalogo_das_outras_quatro_rotas() {
		assertThat(CatalogoDePermissoes.exigencia("GET", "/api/atendimento/sugestoes")).containsExactly("atendimento_sombra", "ver");
		assertThat(CatalogoDePermissoes.exigencia("GET", "/api/atendimento/sugestoes/resumo")).containsExactly("atendimento_sombra", "ver");
		assertThat(CatalogoDePermissoes.exigencia("POST", "/api/atendimento/sugestoes/{pedido_id}/avaliacao"))
				.containsExactly("atendimento_sombra", "editar");
		assertThat(CatalogoDePermissoes.exigencia("GET", "/api/atendimento/numeros/{numero_id}/custos"))
				.containsExactly("atendimento_config", "ver");
		assertThat(CatalogoDePermissoes.exigencia("GET", "/api/atendimento/indicadores")).containsExactly("atendimento_indicadores", "ver");
	}

	// port: test_spec14_indicadores.py::test_ca14_8_sem_a_funcao_403_com_a_funcao_200
	@Test
	void ca15_21_indicadores_sem_a_funcao_403_com_a_funcao_200_e_so_indicadores_nao_abre_conversas_nem_modos() {
		long sem = criarUsuario("sem-ind", Map.of("atendimento_conversas", "editar", "atendimento_sombra", "editar", "atendimento_fila", "editar"));
		long com = criarUsuario("com-ind", Map.of("atendimento_indicadores", "ver"));
		for (String rota : List.of("/indicadores", "/indicadores/sem-resposta", "/indicadores.csv", "/indicadores?so_saude=true")) {
			var r403 = getComo(tokenDoUsuario(sem), rota);
			assertThat(r403.status()).as(rota).isEqualTo(403);
			assertThat(r403.corpo()).isEqualTo("{\"detail\":\"atendimento_indicadores\"}");
			assertThat(getComo(tokenDoUsuario(com), rota).status()).as(rota).isEqualTo(200);
			assertThat(getComo(null, rota).status()).as(rota).isEqualTo(401);
		}
		assertThat(getComo(tokenDoUsuario(com), "/conversas").status()).isEqualTo(403);
		assertThat(getComo(tokenDoUsuario(com), "/modos").status()).isEqualTo(403);
	}

	// port: test_spec32_modos.py::test_ca32_7_so_indicadores_ve_o_modo_mas_nao_a_rota_de_modos
	@Test
	void ca15_21_so_indicadores_ve_modo_e_papel_na_saude() {
		cfg(numA, "modo", "ia_primeiro");
		long com = criarUsuario("so-ind", Map.of("atendimento_indicadores", "ver"));
		var r = getComo(tokenDoUsuario(com), "/indicadores?desde=2026-10-12&ate=2026-10-14");
		assertThat(r.status()).isEqualTo(200);
		var lista = r.json().path("saude").path("numeros").path("lista");
		String modo = null;
		for (var n : lista) {
			if (n.path("numero_id").asLong() == numA) {
				modo = n.path("modo").asString();
			}
		}
		assertThat(modo).isEqualTo("ia_primeiro");
		assertThat(getComo(tokenDoUsuario(com), "/modos").status()).isEqualTo(403);
	}

	@Test
	void ca15_21_sugestoes_sem_atendimento_sombra_403_ver_le_e_nao_avalia_editar_avalia() {
		long c = conv(numA, J1);
		long p = ped(c, "2026-10-16T13:00:00").sombra().salvar();
		long sem = criarUsuario("sem-sombra", Map.of("atendimento_indicadores", "ver", "atendimento_config", "editar"));
		long ver = criarUsuario("ver-sombra", Map.of("atendimento_sombra", "ver"));
		long editar = criarUsuario("editar-sombra", Map.of("atendimento_sombra", "editar"));
		for (String rota : List.of("/sugestoes", "/sugestoes/resumo")) {
			var r = getComo(tokenDoUsuario(sem), rota);
			assertThat(r.status()).isEqualTo(403);
			assertThat(r.corpo()).isEqualTo("{\"detail\":\"atendimento_sombra\"}");
			assertThat(getComo(tokenDoUsuario(ver), rota).status()).isEqualTo(200);
			assertThat(getComo(tokenDoUsuario(editar), rota).status()).isEqualTo(200);
		}
		String url = API + "/sugestoes/" + p + "/avaliacao";
		var negada = http("POST", url, tokenDoUsuario(sem), "{\"avaliacao\":\"boa\"}");
		assertThat(negada.status()).isEqualTo(403);
		assertThat(negada.corpo()).isEqualTo("{\"detail\":\"atendimento_sombra\"}");
		var soVer = http("POST", url, tokenDoUsuario(ver), "{\"avaliacao\":\"boa\"}");
		assertThat(soVer.status()).isEqualTo(403);
		assertThat(soVer.corpo()).isEqualTo("{\"detail\":\"atendimento_sombra\"}");
		assertThat(jdbc.sql("SELECT avaliacao FROM atendimento_pedido WHERE id = ?").param(p).query(String.class).optional()).isEmpty();
		assertThat(http("POST", url, tokenDoUsuario(editar), "{\"avaliacao\":\"boa\"}").status()).isEqualTo(200);
		assertThat(jdbc.sql("SELECT avaliacao FROM atendimento_pedido WHERE id = ?").param(p).query(String.class).single()).isEqualTo("boa");
	}

	@Test
	void ca15_21_custos_sem_atendimento_config_403_com_ver_200() {
		long sem = criarUsuario("sem-cfg", Map.of("atendimento_indicadores", "ver", "atendimento_sombra", "editar"));
		long ver = criarUsuario("ver-cfg", Map.of("atendimento_config", "ver"));
		var r = getComo(tokenDoUsuario(sem), "/numeros/" + numA + "/custos");
		assertThat(r.status()).isEqualTo(403);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"atendimento_config\"}");
		assertThat(getComo(tokenDoUsuario(ver), "/numeros/" + numA + "/custos").status()).isEqualTo(200);
	}

	@Test
	void ca15_21_leituras_negadas_nao_gravam_auditoria_e_o_403_da_avaliacao_nao_grava_o_pedido() {
		long sem = criarUsuario("sem-nada", Map.of("logs", "editar"));
		for (String[] r : rotas()) {
			assertThat(chamarRota(r[0], r[1], tokenDoUsuario(sem)).status()).as(r[1]).isEqualTo(403);
		}
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE avaliacao IS NOT NULL").query(Long.class).single()).isZero();
	}

	@Test
	void ca15_21_dono_passa_em_todas_as_rotas() {
		for (String[] r : rotas()) {
			assertThat(chamarRota(r[0], r[1], tokenDoDono).status()).as(r[1]).isEqualTo(200);
		}
	}

	@Test
	void ca15_21_sem_token_401_ausente_em_todas_as_rotas_e_nada_e_escrito() {
		for (String[] r : rotas()) {
			var resp = chamarRota(r[0], r[1], null);
			assertThat(resp.status()).as(r[1]).isEqualTo(401);
			assertThat(resp.detail()).isEqualTo(AUSENTE);
		}
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE avaliacao IS NOT NULL").query(Long.class).single()).isZero();
		assertThat(auditoriaDoAtendimento()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"lixo", "a.b.c", "outro-segredo", "expirado"})
	void ca15_21_token_ruim_de_outro_segredo_ou_expirado_da_401_invalido_nas_7_rotas(String tipo) {
		String token = switch (tipo) {
			case "outro-segredo" -> assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
					"outro-segredo-qualquer-com-mais-de-32-bytes");
			case "expirado" -> assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-10))), SEGREDO);
			default -> tipo;
		};
		for (String[] r : rotas()) {
			var resp = chamarRota(r[0], r[1], token);
			assertThat(resp.status()).as(r[1]).isEqualTo(401);
			assertThat(resp.detail()).isEqualTo(INVALIDO);
		}
	}

	@Test
	void ca15_21_usuario_inativo_ou_de_sessao_antiga_nao_passa() {
		long inativo = criarUsuario("inativo", Map.of("atendimento_indicadores", "ver"), 1, 0, 0);
		assertThat(getComo(tokenDoUsuario(inativo), "/indicadores").status()).isEqualTo(401);
		long velho = criarUsuario("velho", Map.of("atendimento_indicadores", "ver"), 2, 1, 0);
		assertThat(getComo(tokenDoUsuario(velho, 1), "/indicadores").status()).isEqualTo(401);
	}
}
