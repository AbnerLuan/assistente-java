package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * CAG8.3 (DG8.6): a equipe só vê a agenda de um cliente pelo acesso explícito da ficha (que fica na auditoria do cliente); sem acesso as rotas da agenda recusam o membro; e nenhuma classe da
 * camada da equipe lê tabela {@code agenda_*}.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true", "assistente.suporte.ativo=true"})
class AgendaNaFichaTest extends TesteDaEquipe {

	private static final long B = 2;

	@BeforeEach
	void semear() {
		criarCliente(B, "Cliente B", "ativo");
	}

	@Test
	void cag8_3_sem_sessao_as_rotas_da_agenda_para_a_ficha_recusam() {
		for (String rota : new String[]{"/api/cliente/agenda/situacao", "/api/cliente/agenda/uso-da-ia", "/api/cliente/indicadores/agenda"}) {
			assertThat(status(obterFora(rota, null))).as(rota).isEqualTo(401);
		}
	}

	@Test
	void cag8_3_membro_da_equipe_sem_acesso_aberto_recebe_403_nas_tres_rotas() {
		for (String rota : new String[]{"/api/cliente/agenda/situacao", "/api/cliente/agenda/uso-da-ia", "/api/cliente/indicadores/agenda"}) {
			var r = obterFora(rota, tokenDoDonoDaEquipe());
			assertThat(status(r)).as(rota + " " + texto(r)).isEqualTo(403);
		}
	}

	@Test
	void cag8_3_pelo_acesso_a_situacao_responde_e_a_abertura_e_o_encerramento_ficam_na_auditoria_do_cliente() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", "olhar a agenda"));

		var desligada = obterFora("/api/cliente/agenda/situacao", acesso);
		assertThat(status(desligada)).as(texto(desligada)).isEqualTo(200);
		assertThat(corpo(desligada).toString()).isEqualTo("{\"ligada\":false}");

		var liga = pedirFora("PUT", "/api/equipe/clientes/" + B + "/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da ficha\"}");
		assertThat(status(liga)).isEqualTo(200);
		var ligada = obterFora("/api/cliente/agenda/situacao", acesso);
		assertThat(status(ligada)).as(texto(ligada)).isEqualTo(200);
		assertThat(corpo(ligada).get("ligada").asBoolean()).isTrue();

		var encerrado = pedirFora("DELETE", "/api/equipe/acesso-atual", acesso, null);
		assertThat(status(encerrado)).as(texto(encerrado)).isIn(200, 204);

		var rotas = comoSuperusuario("SELECT string_agg(DISTINCT rota, ',') FROM painel_auditoria WHERE tenant_id = " + B);
		assertThat(rotas).contains("/api/equipe/clientes/{id}/acesso").contains("/api/equipe/acesso-atual");
	}

	@Test
	void cag8_3_nenhuma_classe_da_camada_da_equipe_le_tabela_da_agenda() throws Exception {
		for (String pasta : new String[]{"src/main/java/br/com/confirmia/assistente/equipe", "src/main/java/br/com/confirmia/assistente/base/equipe"}) {
			try (Stream<Path> arquivos = Files.walk(Path.of(pasta))) {
				for (Path arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
					assertThat(Files.readString(arquivo)).as(arquivo.toString()).doesNotContainPattern("(FROM|JOIN|INTO|UPDATE)\s+agenda");
				}
			}
		}
	}
}
