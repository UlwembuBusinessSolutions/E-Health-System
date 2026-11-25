import type { Province } from "@/shared/api/patientRegistration";

// Suggestions for South African city and suburb fields. Staff can still type
// any place: these only save typing. The Pretoria and Johannesburg suburbs
// include every one the City of Tshwane's own registration offers, plus the
// areas its clinics serve.


export const SA_CITIES: Record<Province, string[]> = {
  GAUTENG: [
    "Pretoria",
    "Johannesburg",
    "Centurion",
    "Midrand",
    "Soweto",
    "Sandton",
    "Germiston",
    "Kempton Park",
    "Benoni",
    "Boksburg",
    "Springs",
    "Roodepoort",
    "Krugersdorp",
    "Randfontein",
    "Vereeniging",
    "Vanderbijlpark",
    "Bronkhorstspruit",
    "Cullinan",
  ],
  LIMPOPO: [
    "Polokwane",
    "Thohoyandou",
    "Tzaneen",
    "Mokopane",
    "Lephalale",
    "Bela-Bela",
    "Modimolle",
    "Musina",
    "Giyani",
    "Louis Trichardt",
  ],
  KWAZULU_NATAL: [
    "Durban",
    "Pietermaritzburg",
    "Richards Bay",
    "Newcastle",
    "Ladysmith",
    "Empangeni",
    "Port Shepstone",
    "Ulundi",
    "Vryheid",
    "Ballito",
  ],
  NORTHERN_CAPE: ["Kimberley", "Upington", "Springbok", "Kuruman", "De Aar"],
  NORTH_WEST: ["Mahikeng", "Rustenburg", "Potchefstroom", "Klerksdorp", "Brits", "Vryburg"],
  EASTERN_CAPE: ["Bhisho", "Gqeberha", "East London", "Mthatha", "Makhanda", "Komani", "Kariega"],
  WESTERN_CAPE: ["Cape Town", "Stellenbosch", "Paarl", "George", "Worcester", "Mossel Bay", "Knysna", "Oudtshoorn"],
  MPUMALANGA: ["Mbombela (Nelspruit)", "Emalahleni (Witbank)", "Middelburg", "Secunda", "Ermelo", "Standerton", "Barberton", "White River"],
  FREE_STATE: ["Bloemfontein", "Welkom", "Bethlehem", "Kroonstad", "Sasolburg", "Phuthaditjhaba", "Parys"],
};

const SUBURBS: Record<string, string[]> = {
  pretoria: [
    "Akasia",
    "Atteridgeville",
    "Bronkhorstspruit",
    "Brooklyn",
    "Centurion",
    "Cullinan",
    "Doornpoort",
    "Eersterust",
    "Ga-Rankuwa",
    "Garsfontein",
    "Hammanskraal",
    "Hatfield",
    "Irene",
    "Karenpark",
    "Laudium",
    "Lotus Gardens",
    "Mabopane",
    "Mamelodi",
    "Midstream",
    "Montana",
    "Olievenhoutbosch",
    "Pretoria CBD",
    "Pretoria East",
    "Pretoria North",
    "Pretoria West",
    "Rayton",
    "Roodeplaat",
    "Rosslyn",
    "Shere",
    "Sinoville",
    "Soshanguve",
    "Temba",
    "Valhalla",
    "Winterveld",
    "Wonderboom",
  ],
  johannesburg: [
    "Johannesburg Central",
    "Johannesburg East",
    "Johannesburg North",
    "Johannesburg South",
    "Johannesburg West",
    "Alexandra",
    "Diepsloot",
    "Lenasia",
    "Orange Farm",
    "Randburg",
    "Sandton",
    "Soweto",
  ],
};

export function citySuggestions(province: string | null | undefined): string[] {
  if (province && province in SA_CITIES) return SA_CITIES[province as Province];
  return Object.values(SA_CITIES).flat();
}

export function suburbSuggestions(city: string | null | undefined): string[] {
  return SUBURBS[(city ?? "").trim().toLowerCase()] ?? [];
}
