package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.LeituraDoResumo;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/** Com a chave desligada (o padrão) nada do suporte existe (spec Suporte, CAS.1): nenhum bean, nenhuma tarefa e a rota dá 404. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class SuporteDesligadoTest extends TesteDaEquipe {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void cas1_nenhum_bean_da_fatia_sobe_e_a_rota_da_lista_da_404() {
		assertThat(contexto.getBeansOfType(FotografiaDosClientes.class)).isEmpty();
		assertThat(contexto.getBeansOfType(LeituraDoResumo.class)).isEmpty();
		assertThat(contexto.getBeansOfType(ResumosDosClientes.class)).isEmpty();
		assertThat(contexto.getBeansOfType(ListaDeClientes.class)).isEmpty();
		assertThat(status(obterFora("/api/equipe/suporte/clientes", tokenDoDonoDaEquipe()))).isEqualTo(404);
	}

	@Test
	void cas1_a_chave_vem_desligada_no_application_properties() throws Exception {
		var linhas = java.nio.file.Files.readAllLines(java.nio.file.Path.of("src/main/resources/application.properties"));
		assertThat(linhas).contains("assistente.suporte.ativo=false", "assistente.suporte.fotografia.intervalo=5m");
	}
}
