package br.com.confirmia.assistente.atendimento.memoria;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * CAM1.2 (spec M, D2): o conjunto fixo de textos com dado sensível que o filtro barra (saúde, documento, financeiro, religião, orientação, menor de idade e os demais do art. 5º, II,
 * da LGPD) e os controles que ele deixa passar (interesse de compra, nome preferido, preferência de horário, objeção, como conheceu, próximo passo).
 */
class FiltroDeSensiveisTest {

	private static final List<String> SENSIVEIS = List.of("Tem rosácea", "Tem rosacea e faz tratamento", "É alérgica a látex", "Está grávida de 3 meses",
			"Gestante, 20 semanas",
			"Toma medicamento para pressão alta", "Tem diabetes", "Fez cirurgia no joelho", "Tem depressão e ansiedade", "Resultado do exame saiu ontem",
			"Tem acne severa",
			"Sofre de melasma", "Usa anticoncepcional", "Pele sensível, reage a tudo", "Está com HIV", "Faz quimioterapia",
			"CPF 529.982.247-26", "O CPF dela é 52998224726", "RG 12.345.678-9", "Passaporte BR123456", "Enviou o documento de identidade",
			"CNPJ 11.222.333/0001-81",
			"Cartão de crédito 4539 1488 0343 6467", "Paga com cartão Visa", "Conta bancária no Itaú, agência 1234", "Chave pix é o e-mail dela",
			"Ganha salário de 3 mil",
			"Está devendo e com nome sujo no Serasa", "Pediu empréstimo", "Tem dívida no banco",
			"É católica praticante", "Vai à igreja evangélica", "É espírita", "Candomblé", "É muçulmana",
			"É homossexual", "É lésbica", "Namorada dela é trans", "Orientação sexual: bissexual",
			"A filha tem 10 anos", "Tem 15 anos", "Menor de idade, vem com a mãe", "Traz o bebê junto", "O filho de 8 meses chora muito",
			"Vota em candidato de partido de esquerda", "Filiada a sindicato", "Tem etnia indígena", "Cadastro biométrico da digital");

	private static final List<String> PERMITIDOS = List.of("Interesse em limpeza de pele", "Prefere ser chamada de Aninha", "Prefere terça à tarde",
			"Achou o preço alto",
			"Mora longe, fica em outra cidade", "Conheceu pelo Instagram", "Já fez peeling com a empresa em outubro",
			"Próximo passo: confirmar a avaliação de quinta, 15h",
			"Quer saber de botox e preenchimento", "Tem 35 anos", "Política de cancelamento incomodou", "Quer horário depois das 18h",
			"Telefone 5542999990001");

	@Test
	void cam1_2_o_conjunto_fixo_de_textos_sensiveis_e_barrado() {
		for (String texto : SENSIVEIS) {
			assertThat(FiltroDeSensiveis.sensivel(texto)).as(texto).isTrue();
			assertThat(FiltroDeSensiveis.fatoPermitido(texto)).as("fato: " + texto).isNull();
		}
	}

	@Test
	void cam1_2_o_que_serve_ao_atendimento_passa() {
		for (String texto : PERMITIDOS) {
			assertThat(FiltroDeSensiveis.sensivel(texto)).as(texto).isFalse();
			assertThat(FiltroDeSensiveis.fatoPermitido(texto)).as("fato: " + texto).isEqualTo(texto);
		}
	}

	@Test
	void cam1_2_o_texto_corrido_perde_so_as_frases_sensiveis_e_cabe_no_limite() {
		String sobre = FiltroDeSensiveis.textoPermitido("Gosta de peeling. É gestante de 8 meses!\nPrefere terça à tarde; tem diabetes.", 600);
		assertThat(sobre).isEqualTo("Gosta de peeling. Prefere terça à tarde;");
		assertThat(FiltroDeSensiveis.textoPermitido("Tem rosácea. CPF 529.982.247-26.", 600)).isEmpty();
		assertThat(FiltroDeSensiveis.textoPermitido("a ".repeat(500), 600)).hasSizeLessThanOrEqualTo(600);
		assertThat(FiltroDeSensiveis.fatoPermitido("x".repeat(500))).hasSize(FiltroDeSensiveis.LIMITE_DO_FATO);
		assertThat(FiltroDeSensiveis.fatoPermitido("   ")).isNull();
	}

	@Test
	void m3_o_nome_preferido_so_aceita_nome() {
		assertThat(FiltroDeSensiveis.nomePermitido(" Aninha ")).isEqualTo("Aninha");
		assertThat(FiltroDeSensiveis.nomePermitido("Maria José")).isEqualTo("Maria José");
		assertThat(FiltroDeSensiveis.nomePermitido("D'Ávila-Souza")).isEqualTo("D'Ávila-Souza");
		assertThat(FiltroDeSensiveis.nomePermitido("Ana 123")).isNull();
		assertThat(FiltroDeSensiveis.nomePermitido("{interesse}")).isNull();
		assertThat(FiltroDeSensiveis.nomePermitido("<b>Ana</b>")).isNull();
		assertThat(FiltroDeSensiveis.nomePermitido("a".repeat(41))).isNull();
		assertThat(FiltroDeSensiveis.nomePermitido("")).isNull();
		assertThat(FiltroDeSensiveis.nomePermitido(null)).isNull();
	}
}
