package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import br.com.confirmia.assistente.atendimento.relatorios.infra.RepositorioDaConfigDoRelatorio;

/**
 * Com {@code assistente.relatorios.conta-em-reais.ativo} desligada (o padrão; os relatórios da R1 ligados): nenhum bean da config sobe, as rotas dão 404 e o relatório sai
 * como na R1, sem o bloco nem o motivo.
 */
class ContaEmReaisDesligadaTest extends BaseDosRelatorios {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void nenhum_bean_da_config_sobe_e_as_rotas_dao_404() {
		assertThat(contexto.getBeanNamesForType(ConfigDoRelatorioController.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(ConfigDoRelatorio.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(RepositorioDaConfigDoRelatorio.class)).isEmpty();
		String gestao = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		assertThat(status(obterFora("/api/cliente/relatorios/config", gestao))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", "/api/cliente/relatorios/config", gestao, "{\"valor_medio_centavos\":35000}")))
				.as("sem a rota, o PUT cai no padrão /{id}, que só tem GET: 405, e nada grava").isEqualTo(405);
		assertThat(comoSuperusuario("SELECT count(*) FROM relatorio_config")).isEqualTo("0");
	}

	@Test
	void a_previa_sai_sem_o_bloco_e_sem_o_motivo() {
		String gestao = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		var conteudo = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", gestao)).get("conteudo");
		assertThat(conteudo.has("conta_em_reais")).isFalse();
		assertThat(conteudo.has("conta_em_reais_motivo")).isFalse();
	}
}
