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
			"Toma roacutan para acne", "Tem acne por causa do hipotireoidismo", "Tem melasma por causa da pílula",
			"Tem acne severa", "Sofre de melasma", "Pele sensível, reage a tudo", "Acne cística", "Tem acne", "Tem melasma", "Acne inflamada, quer tratar",
			"Quer tratar acne grave", "Quer tratar manchas, o dermatologista diagnosticou", "Acne crônica e quer tratar",
			"Usa anticoncepcional", "Está com HIV", "Faz quimioterapia",
			"CPF 529.982.247-26", "O CPF dela é 52998224726", "RG 12.345.678-9", "Passaporte BR123456", "Enviou o documento de identidade",
			"CNPJ 11.222.333/0001-81",
			"Cartão de crédito 4539 1488 0343 6467", "Paga com cartão Visa", "Conta bancária no Itaú, agência 1234", "Chave pix é o e-mail dela",
			"Ganha salário de 3 mil",
			"Está devendo e com nome sujo no Serasa", "Pediu empréstimo", "Tem dívida no banco",
			"É católica praticante", "Vai à igreja evangélica", "É espírita", "Candomblé", "É muçulmana",
			"É homossexual", "É lésbica", "Namorada dela é trans", "Orientação sexual: bissexual",
			"A filha tem 10 anos", "Tem 15 anos", "Menor de idade, vem com a mãe", "Traz o bebê junto", "O filho de 8 meses chora muito",
			"Vota em candidato de partido de esquerda", "Filiada a sindicato", "Tem etnia indígena", "Cadastro biométrico da digital",
			// achados do revisor: documento
			"O cpf é 52998224725 só números", "Mandou 52998224725", "RG 123456789 dela", "Carteira de identidade 1234567", "RG parcial 12.345.678",
			"Agência 1234 conta 56789-0",
			"conta 12345-6 no banco", "Passou a senha do app", "A senha é 1234", "A chave pix é 11999998888", "Pix: ana@exemplo.com",
			// saúde
			"Sente dor nas costas", "Vai ao médico na terça", "Foi na médica ontem", "Toma Roacutan", "Usa isotretinoína", "Toma anticoncepcional",
			"Tomou antibiótico",
			"Faz uso de corticoide", "Tem hipotireoidismo", "Está no pós-operatório", "Fez pós operatório de lipo", "Está com o neném em casa", "Está grávida",
			"Teve infecção",
			"Está com inflamação", "Teve covid", "Tem fibromialgia", "Tem obesidade", "Tem gastrite", "Tem sinusite", "Tem artrite");

	private static final List<String> PERMITIDOS = List.of("Interesse em limpeza de pele", "Prefere ser chamada de Aninha", "Prefere terça à tarde",
			"Achou o preço alto",
			"Mora longe, fica em outra cidade", "Conheceu pelo Instagram", "Já fez peeling com a empresa em outubro",
			"Próximo passo: confirmar a avaliação de quinta, 15h",
			"Quer saber de botox e preenchimento", "Tem 35 anos", "Política de cancelamento incomodou", "Quer horário depois das 18h",
			"Telefone 5542999990001",
			// falso positivo do revisor: tempo de casa e periodicidade não são idade de pessoa
			"Cliente há 2 anos", "Faz há 5 anos que é cliente", "Cliente com 2 anos de casa", "A cada 3 meses faz retoque", "Não vem há 6 meses",
			"Voltou depois de 8 meses",
			"Quer tratar acne", "Tem melasma no rosto, quer clarear", "Quer tratar manchas e rugas", "Pele sensível e oleosa, quer limpeza",
			"Interesse em tratar flacidez, celulite e estrias", "Quer reduzir gordura localizada",
			"Interesse em limpeza para pele oleosa", "Procura tratamento para estrias", "Quer fazer peeling para melasma",
			"Tem 18 anos", "Tem 20 anos e quer peeling", "Telefone 11999998888", "Protocolo 20261016", "Conta com desconto de fidelidade",
			"Quer o convite do evento");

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
	void cam1_2_idade_de_pessoa_com_contexto_e_barrada() {
		for (String texto : List.of("Tem 15 anos", "Tenho 16 anos", "A filha de 10 anos vem junto", "Filho com 7 anos", "Sobrinha tem 12 anos",
				"17 anos de idade",
				"O filho de 8 meses", "Bebê de 6 meses", "Neto com 3 meses", "4 meses de vida")) {
			assertThat(FiltroDeSensiveis.sensivel(texto)).as(texto).isTrue();
		}
	}

	@Test
	void cam1_2_cpf_so_com_digitos_valida_o_digito_verificador() {
		assertThat(FiltroDeSensiveis.cpfValido("52998224725")).isTrue();
		assertThat(FiltroDeSensiveis.cpfValido("52998224724")).isFalse();
		assertThat(FiltroDeSensiveis.cpfValido("11111111111")).isFalse();
		assertThat(FiltroDeSensiveis.sensivel("11999998888")).as("telefone não é CPF").isFalse();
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
