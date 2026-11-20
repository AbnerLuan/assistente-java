package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;

/** CA08.28 com a chave assistente.lembretes.tarefas-de-fundo=false (a dos testes): nada roda sozinho. */
@Timeout(60)
class LembretesTarefasDeFundoDesligadasTest extends BaseDoTratador {

	@Autowired
	private ObjectProvider<DisparoDeLembretes> lembretes;

	@Test
	void ca08_28_com_a_chave_desligada_o_laco_nao_roda_e_um_vencido_nao_sai_sozinho() {
		assertThat(env.getProperty("assistente.lembretes.tarefas-de-fundo")).isEqualTo("false");
		var bean = lembretes.getIfAvailable();
		assertThat(bean).isNotNull();
		assertThat(((SmartLifecycle) bean).isRunning()).isFalse();
		long c = autorizada(CLIENTE);
		semearLembrete(c, "nao sai sozinho", agoraMais(-60));
		dormir(1500);
		assertThat(envios()).isEmpty();
		// controle: o mesmo bean funciona quando chamado direto (é o que os testes fazem)
		lembretes.getIfAvailable().verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: nao sai sozinho");
	}

	@Test
	void ca08_28_a_chave_dos_testes_esta_desligada_nos_dois_arquivos_de_configuracao() throws Exception {
		var props = new java.util.Properties();
		try (var in = java.nio.file.Files.newBufferedReader(java.nio.file.Path.of("src/test/resources/application.properties"))) {
			props.load(in);
		}
		assertThat(props.getProperty("assistente.lembretes.tarefas-de-fundo")).isEqualTo("false");
		assertThat(java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/application-test.yml")))
			.contains("lembretes:").contains("tarefas-de-fundo: false");
	}

	@Test
	void ca08_28_o_padrao_de_producao_liga_o_laco() throws Exception {
		assertThat(java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/application.properties")))
			.contains("assistente.lembretes.tarefas-de-fundo=true");
	}
}
