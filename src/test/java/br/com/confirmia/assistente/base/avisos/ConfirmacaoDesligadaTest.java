package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/** Spec J, CAJ.15: com a chave desligada (o padrão) nenhum e-mail de aceite sai, em nenhum dos três caminhos. */
@TestPropertySource(properties = "assistente.avisos-juridicos.ativo=false")
class ConfirmacaoDesligadaTest extends BaseDoCadastro {

	private boolean saiuConfirmacao() {
		return carteiro.enviados().stream().anyMatch(e -> e.chaveDeIdempotencia().startsWith("aceite:"));
	}

	@Test
	void caj15_sem_a_chave_nada_sai_no_cadastro_no_painel_e_no_aceite_manual() throws Exception {
		cadastrar("ana@clinica.exemplo.test");
		assertThat(status(verificar(carteiro.tokenDoUltimo()))).isEqualTo(200);

		var a = criarCliente("Clínica do Aceite", "resp@clinica.exemplo.test");
		liberarDaTrocaDeSenha(a);
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documentos", List.of(Map.of("documento", "termo-do-teste", "versao", "2")))))).isEqualTo(201);
		assertThat(status(enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "termos-de-uso", "versao", "2", "evidencia", "Aceitou por escrito no WhatsApp")))).isEqualTo(201);

		Thread.sleep(700);
		assertThat(saiuConfirmacao()).isFalse();
	}
}
