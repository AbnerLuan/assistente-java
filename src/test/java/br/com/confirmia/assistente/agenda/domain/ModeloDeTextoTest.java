package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** CAG5.9 (unidade): o modelo de texto da confirmação e do lembrete. */
class ModeloDeTextoTest {

	@Test
	void o_texto_valido_volta_aparado_sem_erro() {
		var r = ModeloDeTexto.conferir("  Oi {nome}! {servico} {dia} às {hora} com {profissional} em {negocio}.  ");
		assertThat(r.erro()).isNull();
		assertThat(r.texto()).startsWith("Oi {nome}!").endsWith("{negocio}.");
	}

	@Test
	void falta_de_dia_ou_hora_chave_desconhecida_ou_aberta_e_o_tamanho_sao_erros_em_portugues() {
		assertThat(ModeloDeTexto.conferir("só {dia}").erro()).isEqualTo("o texto precisa ter {dia} e {hora}");
		assertThat(ModeloDeTexto.conferir("só {hora}").erro()).isEqualTo("o texto precisa ter {dia} e {hora}");
		assertThat(ModeloDeTexto.conferir("{dia} {hora} {telefone}").erro()).startsWith("a chave {telefone} não existe");
		assertThat(ModeloDeTexto.conferir("{dia} {hora} {nome").erro()).isEqualTo("tem uma chave { sem fechar: feche com }");
		assertThat(ModeloDeTexto.conferir("{dia} {hora} {{nome}}").erro()).contains("sem fechar");
		assertThat(ModeloDeTexto.conferir("{dia} {hora} }").erro()).contains("sem abrir");
		assertThat(ModeloDeTexto.conferir("   ").erro()).isEqualTo("informe de 1 a 300 caracteres, ou deixe em branco");
		assertThat(ModeloDeTexto.conferir("{dia}{hora}" + "x".repeat(290)).erro()).as("301").isNotNull();
		assertThat(ModeloDeTexto.conferir("{dia}{hora}" + "x".repeat(289)).erro()).as("300 cabem").isNull();
	}

	@Test
	void montar_troca_as_chaves_e_arruma_o_espaco_da_chave_vazia() {
		var valores = Map.of("nome", "Ana", "servico", "Corte", "dia", "amanhã, quinta, 12/12", "hora", "15:00", "profissional", "", "negocio", "Studio");
		assertThat(ModeloDeTexto.montar("Oi, {nome}! {servico} {dia}, às {hora} {profissional}. {negocio}", valores))
				.isEqualTo("Oi, Ana! Corte amanhã, quinta, 12/12, às 15:00. Studio");
	}
}
