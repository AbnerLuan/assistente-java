package br.com.confirmia.assistente.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CAG1.21: no perfil PESSOAL nenhum bean da agenda sobe (as tabelas existem nos dois bancos e ficam vazias, garantia 7). */
@TestPropertySource(properties = {"assistente.perfil=PESSOAL", "assistente.agenda.ativo=true"})
class AgendaNoPessoalTest extends TesteBase {

	@Autowired
	ApplicationContext contexto;

	@Test
	void cag1_21_no_pessoal_nenhum_bean_da_agenda() {
		var nomes = contexto.getBeanDefinitionNames();
		var daAgenda = java.util.Arrays.stream(nomes).map(n -> contexto.getType(n)).filter(java.util.Objects::nonNull)
				.filter(tipo -> tipo.getName().startsWith("br.com.confirmia.assistente.agenda.")).map(Class::getName).toList();
		assertThat(daAgenda).isEmpty();
	}
}
