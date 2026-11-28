package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/** Spec J, CAJ.1: com a chave desligada (o padrão) nenhum bean da tarefa existe e nenhum e-mail sai. */
@TestPropertySource(properties = "assistente.avisos-juridicos.ativo=false")
class AvisoDesligadoTest extends BaseDoCadastro {

	@Autowired
	ApplicationContext contexto;

	@BeforeEach
	void dia() {
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 27, 9, 0));
	}

	@Test
	void caj1_sem_a_chave_nenhum_bean_da_tarefa_sobe() {
		assertThat(contexto.getBeanNamesForType(AvisoDoFimDoTeste.class)).isEmpty();
		assertThat(carteiro.enviados()).isEmpty();
	}

	@Test
	void caj1_a_chave_vem_desligada_no_application_properties() throws Exception {
		String texto = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/application.properties"));
		assertThat(texto).contains("assistente.avisos-juridicos.ativo=false");
	}
}
