import { useCallback, useMemo } from "react";
import { useQuery } from "@tanstack/react-query";
import { getCatalogueLookups, type CatalogueListCode, type CatalogueLookup, type CatalogueLookupList } from "@/shared/api/pharmacyCatalogue";
import { pharmacyKeys } from "@/pharmacy/lib/queryKeys";

// Lists whose order means something (levels, temperatures) keep the server's
// order; the rest read best sorted naturally, so P2 comes before P10.
const SERVER_ORDERED = new Set<CatalogueListCode>(["FORMULARY_LEVEL", "EML_STATUS", "STORAGE_TEMPERATURE", "DIRECTION"]);

// Every catalogue dropdown reads from this one query. Adding or renaming a
// choice anywhere invalidates it, so all the selects on screen change together.
export function useCatalogueLookups() {
  const query = useQuery({ queryKey: pharmacyKeys.catalogue.lookups, queryFn: getCatalogueLookups, staleTime: 5 * 60_000 });

  const lists = useMemo<CatalogueLookupList[]>(
    () =>
      (query.data?.lists ?? []).map((list) =>
        SERVER_ORDERED.has(list.code)
          ? list
          : { ...list, items: [...list.items].sort((a, b) => a.label.localeCompare(b.label, undefined, { numeric: true, sensitivity: "base" })) },
      ),
    [query.data],
  );
  const byCode = useMemo(() => new Map(lists.map((list) => [list.code, list])), [lists]);

  const items = useCallback((code: CatalogueListCode): CatalogueLookup[] => byCode.get(code)?.items ?? [], [byCode]);
  const label = useCallback(
    (code: CatalogueListCode, id: string | null | undefined): string | undefined =>
      id ? byCode.get(code)?.items.find((item) => item.id === id)?.label : undefined,
    [byCode],
  );

  return { query, lists, items, label, atcCodes: query.data?.atcCodes ?? [] };
}

export type CatalogueLookupsApi = ReturnType<typeof useCatalogueLookups>;
